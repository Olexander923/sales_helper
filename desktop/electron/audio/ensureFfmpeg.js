const { execFileSync } = require('child_process');
const fs = require('fs');
const http = require('http');
const https = require('https');
const os = require('os');
const path = require('path');
const { app } = require('electron');
const { resolveFfmpegPath, supportsWasapi } = require('./loopback');

const MARKER = 'ffmpeg-7.1-full_build';

function installRoot() {
  const base = process.env.LOCALAPPDATA || app.getPath('userData');
  return path.join(base, 'sales-helper', 'ffmpeg');
}

function installedExe() {
  return path.join(installRoot(), MARKER, 'bin', 'ffmpeg.exe');
}

function findReadyFfmpeg(preferred) {
  if (preferred && preferred !== 'ffmpeg' && fs.existsSync(preferred) && supportsWasapi(preferred)) {
    return preferred;
  }
  const bundled = installedExe();
  if (fs.existsSync(bundled) && supportsWasapi(bundled)) {
    return bundled;
  }
  const resolved = resolveFfmpegPath(preferred || 'ffmpeg');
  if (resolved && supportsWasapi(resolved)) {
    return resolved;
  }
  return null;
}

function downloadFile(url, dest, onProgress) {
  return new Promise((resolve, reject) => {
    const file = fs.createWriteStream(dest);
    const lib = url.startsWith('https') ? https : http;
    const req = lib.get(url, (res) => {
      if (res.statusCode >= 300 && res.statusCode < 400 && res.headers.location) {
        file.close();
        fs.unlink(dest, () => {});
        downloadFile(res.headers.location, dest, onProgress).then(resolve, reject);
        return;
      }
      if (res.statusCode !== 200) {
        file.close();
        fs.unlink(dest, () => {});
        reject(new Error(`download HTTP ${res.statusCode}`));
        return;
      }
      const total = Number(res.headers['content-length'] || 0);
      let got = 0;
      res.on('data', (chunk) => {
        got += chunk.length;
        if (onProgress && total) {
          onProgress(Math.min(99, Math.round((got / total) * 100)), got, total);
        }
      });
      res.pipe(file);
      file.on('finish', () => file.close(() => resolve(dest)));
    });
    req.on('error', (err) => {
      file.close();
      fs.unlink(dest, () => {});
      reject(err);
    });
  });
}

function extractZip(zipPath, destDir) {
  fs.mkdirSync(destDir, { recursive: true });
  // Windows 10+ ships tar.exe that can extract .zip
  execFileSync('tar', ['-xf', zipPath, '-C', destDir], {
    windowsHide: true,
    stdio: ['ignore', 'ignore', 'pipe'],
    timeout: 300000,
  });
}

/**
 * Ensure a WASAPI-capable ffmpeg exists. Downloads full build automatically if needed.
 * @returns {{ ok: boolean, ffmpegPath?: string, downloaded?: boolean, reason?: string }}
 */
async function ensureFfmpeg({ preferred, feedBase, onProgress } = {}) {
  const existing = findReadyFfmpeg(preferred);
  if (existing) {
    return { ok: true, ffmpegPath: existing, downloaded: false };
  }

  if (process.platform !== 'win32') {
    return { ok: false, reason: 'ffmpeg auto-install only on Windows' };
  }

  const base = String(feedBase || 'http://176.108.247.210').replace(/\/$/, '');
  const url = `${base}/desktop-updates/ffmpeg-full.zip`;
  const root = installRoot();
  const zip = path.join(os.tmpdir(), 'sales-helper-ffmpeg-full.zip');

  fs.mkdirSync(root, { recursive: true });
  if (typeof onProgress === 'function') {
    onProgress(0, 'Скачиваю ffmpeg для захвата звонилки…');
  }

  try {
    await downloadFile(url, zip, (percent) => {
      if (typeof onProgress === 'function') {
        onProgress(percent, `Скачиваю ffmpeg… ${percent}%`);
      }
    });
  } catch (err) {
    return { ok: false, reason: `Не удалось скачать ffmpeg: ${err.message || err}` };
  }

  if (typeof onProgress === 'function') {
    onProgress(99, 'Распаковываю ffmpeg…');
  }

  try {
    // Clean previous partial extract of this marker
    const markerDir = path.join(root, MARKER);
    if (fs.existsSync(markerDir)) {
      fs.rmSync(markerDir, { recursive: true, force: true });
    }
    extractZip(zip, root);
  } catch (err) {
    return { ok: false, reason: `Не удалось распаковать ffmpeg: ${err.message || err}` };
  }

  const exe = installedExe();
  if (!fs.existsSync(exe)) {
    return { ok: false, reason: `После установки не найден ${exe}` };
  }
  if (!supportsWasapi(exe)) {
    return { ok: false, reason: 'Скачанный ffmpeg без WASAPI' };
  }

  if (typeof onProgress === 'function') {
    onProgress(100, 'ffmpeg готов');
  }
  return { ok: true, ffmpegPath: exe, downloaded: true };
}

module.exports = { ensureFfmpeg, findReadyFfmpeg, installRoot, installedExe };
