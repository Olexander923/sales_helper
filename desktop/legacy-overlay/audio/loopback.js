const { spawn } = require('child_process');
const { EventEmitter } = require('events');

/**
 * Windows WASAPI loopback via ffmpeg (Zoiper / system playback → PCM s16le 16 kHz mono).
 * Requires ffmpeg on PATH. Special device name "loopback" captures default render device.
 */
class LoopbackCapture extends EventEmitter {
  constructor({ sampleRate = 16000, ffmpegPath = 'ffmpeg' } = {}) {
    super();
    this.sampleRate = sampleRate;
    this.ffmpegPath = ffmpegPath;
    this.proc = null;
  }

  start() {
    if (process.platform !== 'win32') {
      this.emit('error', new Error('WASAPI loopback is only available on Windows'));
      return;
    }
    if (this.proc) {
      return;
    }

    const args = [
      '-hide_banner', '-loglevel', 'error',
      '-f', 'wasapi',
      '-i', 'loopback',
      '-ac', '1',
      '-ar', String(this.sampleRate),
      '-f', 's16le',
      'pipe:1',
    ];

    // ~200 ms of s16le mono at sampleRate
    this.frameBytes = Math.floor(this.sampleRate * 2 * 0.2);
    this.pending = Buffer.alloc(0);

    this.proc = spawn(this.ffmpegPath, args, { stdio: ['ignore', 'pipe', 'pipe'] });
    this.proc.stdout.on('data', (chunk) => {
      this.pending = Buffer.concat([this.pending, chunk]);
      while (this.pending.length >= this.frameBytes) {
        const frame = this.pending.subarray(0, this.frameBytes);
        this.pending = this.pending.subarray(this.frameBytes);
        this.emit('pcm', Buffer.from(frame));
      }
    });
    this.proc.stderr.on('data', (buf) => this.emit('log', buf.toString()));
    this.proc.on('exit', (code) => {
      this.proc = null;
      this.emit('exit', code);
    });
    this.proc.on('error', (err) => this.emit('error', err));
  }

  stop() {
    if (this.proc) {
      this.proc.kill('SIGTERM');
      this.proc = null;
    }
    this.pending = Buffer.alloc(0);
  }
}

module.exports = { LoopbackCapture };
