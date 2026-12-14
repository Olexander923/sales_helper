const { spawn, execFileSync } = require('child_process');
const fs = require('fs');
const os = require('os');
const path = require('path');
const { EventEmitter } = require('events');

function collectFfmpegCandidates(preferred) {
  const candidates = [];
  const push = (value) => {
    if (value && !candidates.includes(value)) {
      candidates.push(value);
    }
  };

  push(preferred && preferred !== 'ffmpeg' ? preferred : null);
  push(process.env.SALES_HELPER_FFMPEG);

  if (process.platform === 'win32') {
    try {
      const found = execFileSync('where.exe', ['ffmpeg'], {
        encoding: 'utf8',
        windowsHide: true,
        timeout: 5000,
      })
        .split(/\r?\n/)
        .map((line) => line.trim())
        .filter((line) => line.toLowerCase().endsWith('ffmpeg.exe'));
      for (const item of found) {
        push(item);
      }
    } catch {
      // not on PATH
    }

    const local = process.env.LOCALAPPDATA || path.join(os.homedir(), 'AppData', 'Local');
    const searchRoots = [
      path.join(local, 'ffmpeg'),
      path.join(process.env.ProgramFiles || 'C:\\Program Files', 'ffmpeg'),
      path.join(process.env['ProgramFiles(x86)'] || 'C:\\Program Files (x86)', 'ffmpeg'),
    ];
    for (const root of searchRoots) {
      if (!fs.existsSync(root)) {
        continue;
      }
      const stack = [root];
      while (stack.length) {
        const dir = stack.pop();
        let entries;
        try {
          entries = fs.readdirSync(dir, { withFileTypes: true });
        } catch {
          continue;
        }
        for (const entry of entries) {
          const full = path.join(dir, entry.name);
          if (entry.isDirectory()) {
            stack.push(full);
          } else if (entry.isFile() && entry.name.toLowerCase() === 'ffmpeg.exe') {
            push(full);
          }
        }
      }
    }
  }

  push('ffmpeg');
  return candidates;
}

function scoreFfmpegCandidate(ffmpegPath) {
  const lower = String(ffmpegPath || '').toLowerCase();
  let score = 0;
  if (lower.includes('full_build') || lower.includes('full-shared') || lower.includes('\\full\\')) {
    score += 100;
  }
  if (lower.includes('essentials')) {
    score -= 40;
  }
  return score;
}

function demuxerList(ffmpegPath) {
  try {
    return execFileSync(ffmpegPath, ['-hide_banner', '-demuxers'], {
      encoding: 'utf8',
      windowsHide: true,
      timeout: 8000,
      stdio: ['ignore', 'pipe', 'pipe'],
    });
  } catch (err) {
    return `${err.stdout || ''}\n${err.stderr || ''}`;
  }
}

function supportsWasapi(ffmpegPath) {
  // Require the demuxer line, not a random "wasapi" mention.
  return /^ D\s+wasapi\b/m.test(demuxerList(ffmpegPath));
}

function resolveFfmpegPath(preferred) {
  const candidates = collectFfmpegCandidates(preferred).sort(
    (a, b) => scoreFfmpegCandidate(b) - scoreFfmpegCandidate(a),
  );

  let fallback = candidates[0] || 'ffmpeg';
  for (const candidate of candidates) {
    if (candidate !== 'ffmpeg' && !fs.existsSync(candidate)) {
      continue;
    }
    fallback = candidate;
    if (supportsWasapi(candidate)) {
      return candidate;
    }
  }
  return fallback;
}

function listWasapiDevices(ffmpegPath) {
  try {
    execFileSync(ffmpegPath, ['-hide_banner', '-list_devices', 'true', '-f', 'wasapi', '-i', 'dummy'], {
      encoding: 'utf8',
      windowsHide: true,
      timeout: 8000,
      stdio: ['ignore', 'pipe', 'pipe'],
    });
    return '';
  } catch (err) {
    // ffmpeg prints device list to stderr and exits non-zero
    return `${err.stdout || ''}\n${err.stderr || ''}`;
  }
}

/**
 * Windows WASAPI loopback via ffmpeg (softphone playback → PCM s16le 16 kHz mono).
 */
class LoopbackCapture extends EventEmitter {
  constructor({ sampleRate = 16000, ffmpegPath = 'ffmpeg' } = {}) {
    super();
    this.sampleRate = sampleRate;
    this.ffmpegPath = resolveFfmpegPath(ffmpegPath);
    this.proc = null;
    this.stderrBuf = '';
    this.gotPcm = false;
    this.failReason = null;
    this.device = null;
  }

  fail(reason) {
    this.failReason = String(reason || 'loopback_failed');
    this.emit('error', new Error(this.failReason));
  }

  spawnCapture(device) {
    const args = [
      '-hide_banner',
      '-loglevel',
      'warning',
      '-f',
      'wasapi',
      '-i',
      device,
      '-ac',
      '1',
      '-ar',
      String(this.sampleRate),
      '-f',
      's16le',
      'pipe:1',
    ];

    this.frameBytes = Math.floor(this.sampleRate * 2 * 0.2);
    this.pending = Buffer.alloc(0);
    this.stderrBuf = '';
    this.gotPcm = false;
    this.device = device;

    this.proc = spawn(this.ffmpegPath, args, {
      stdio: ['ignore', 'pipe', 'pipe'],
      windowsHide: true,
      env: process.env,
    });

    this.proc.stdout.on('data', (chunk) => {
      this.gotPcm = true;
      this.pending = Buffer.concat([this.pending, chunk]);
      while (this.pending.length >= this.frameBytes) {
        const frame = this.pending.subarray(0, this.frameBytes);
        this.pending = this.pending.subarray(this.frameBytes);
        this.emit('pcm', Buffer.from(frame));
      }
    });

    this.proc.stderr.on('data', (buf) => {
      const text = buf.toString();
      this.stderrBuf = (this.stderrBuf + text).slice(-4000);
      this.emit('log', text);
    });

    this.proc.on('exit', (code) => {
      this.proc = null;
      this.emit('exit', code);
    });

    this.proc.on('error', (err) => {
      this.proc = null;
      const hint =
        err.code === 'ENOENT'
          ? `ffmpeg не найден (${this.ffmpegPath}). PowerShell: irm http://176.108.247.210/desktop-updates/install-ffmpeg-full.ps1 | iex`
          : String(err.message || err);
      this.fail(hint);
    });
  }

  /**
   * Start capture and wait until PCM / stable process / clear failure.
   * Attaches waiters before spawn so early errors are not lost.
   */
  async startAndWait(timeoutMs = 4000) {
    if (process.platform !== 'win32') {
      return { ok: false, reason: 'WASAPI loopback only on Windows', ffmpegPath: this.ffmpegPath };
    }
    if (this.proc) {
      return { ok: true, already: true, ffmpegPath: this.ffmpegPath, device: this.device };
    }

    if (!supportsWasapi(this.ffmpegPath)) {
      return {
        ok: false,
        reason:
          `В ffmpeg нет WASAPI (${this.ffmpegPath}). В PowerShell: irm http://176.108.247.210/desktop-updates/install-ffmpeg-full.ps1 | iex`,
        ffmpegPath: this.ffmpegPath,
      };
    }

    const deviceList = listWasapiDevices(this.ffmpegPath);
    const devices = ['loopback'];
    // Prefer names that look like speakers / headphones for loopback-style capture hints in logs.
    const named = [...deviceList.matchAll(/"([^"]+)"/g)].map((m) => m[1]);
    for (const name of named) {
      if (/loopback/i.test(name)) {
        devices.unshift(name);
      }
    }

    let lastReason = '';
    for (const device of [...new Set(devices)]) {
      const result = await this.tryDevice(device, timeoutMs);
      if (result.ok) {
        return result;
      }
      lastReason = result.reason || lastReason;
      this.stop();
    }

    return {
      ok: false,
      reason: lastReason || this.failReason || 'ffmpeg не захватил loopback',
      ffmpegPath: this.ffmpegPath,
      devicesTried: devices,
      deviceListHint: deviceList.slice(0, 800),
    };
  }

  tryDevice(device, timeoutMs) {
    return new Promise((resolve) => {
      let settled = false;
      const finish = (result) => {
        if (settled) {
          return;
        }
        settled = true;
        cleanup();
        resolve(result);
      };

      const onPcm = () => finish({ ok: true, ffmpegPath: this.ffmpegPath, device });
      const onError = (err) =>
        finish({ ok: false, reason: String(err.message || err), ffmpegPath: this.ffmpegPath, device });
      const onExit = (code) => {
        if (this.gotPcm) {
          return;
        }
        let detail = this.stderrBuf.trim() || `ffmpeg exit ${code}`;
        if (/Unknown input format:\s*'wasapi'/i.test(detail)) {
          detail =
            'ffmpeg без WASAPI. PowerShell: irm http://176.108.247.210/desktop-updates/install-ffmpeg-full.ps1 | iex';
        }
        finish({ ok: false, reason: detail, ffmpegPath: this.ffmpegPath, device });
      };

      const cleanup = () => {
        this.off('pcm', onPcm);
        this.off('error', onError);
        this.off('exit', onExit);
        clearTimeout(timer);
      };

      this.on('pcm', onPcm);
      this.on('error', onError);
      this.on('exit', onExit);

      try {
        this.spawnCapture(device);
      } catch (err) {
        finish({ ok: false, reason: String(err.message || err), ffmpegPath: this.ffmpegPath, device });
        return;
      }

      const timer = setTimeout(() => {
        if (this.gotPcm) {
          finish({ ok: true, ffmpegPath: this.ffmpegPath, device });
        } else if (this.proc) {
          // Process alive, silence is OK until softphone plays audio.
          finish({ ok: true, pending: true, ffmpegPath: this.ffmpegPath, device });
        } else {
          finish({
            ok: false,
            reason: this.stderrBuf.trim() || this.failReason || `ffmpeg не запустился (${device})`,
            ffmpegPath: this.ffmpegPath,
            device,
          });
        }
      }, timeoutMs);
    });
  }

  stop() {
    if (this.proc) {
      try {
        this.proc.kill('SIGTERM');
      } catch {
        // ignore
      }
      this.proc = null;
    }
    this.pending = Buffer.alloc(0);
  }
}

module.exports = { LoopbackCapture, resolveFfmpegPath, supportsWasapi };
