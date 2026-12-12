const { app, BrowserWindow, screen, ipcMain } = require('electron');
const path = require('path');
const { LoopbackCapture } = require('./audio/loopback');

const BACKEND_WS_URL = process.env.SALES_HELPER_WS_URL || 'ws://localhost:8100/ws/call';
const FFMPEG_PATH = process.env.SALES_HELPER_FFMPEG || 'ffmpeg';

let overlay = null;
let loopback = null;

function createOverlay() {
  const { workArea } = screen.getPrimaryDisplay();
  const width = 400;
  const height = 360;

  overlay = new BrowserWindow({
    width,
    height,
    x: workArea.x + workArea.width - width - 16,
    y: workArea.y + workArea.height - height - 16,
    frame: false,
    transparent: true,
    resizable: true,
    alwaysOnTop: true,
    skipTaskbar: true,
    webPreferences: {
      preload: path.join(__dirname, 'preload.js'),
      contextIsolation: true,
      nodeIntegration: false,
      additionalArguments: [`--backend-ws-url=${BACKEND_WS_URL}`],
    },
  });

  overlay.setAlwaysOnTop(true, 'screen-saver');
  overlay.loadFile(path.join(__dirname, 'overlay.html'));
}

ipcMain.handle('audio:start-loopback', () => {
  if (process.platform !== 'win32') {
    return { ok: false, reason: 'not_windows' };
  }
  if (loopback) {
    return { ok: true, already: true };
  }
  loopback = new LoopbackCapture({ ffmpegPath: FFMPEG_PATH });
  loopback.on('pcm', (chunk) => {
    if (overlay && !overlay.isDestroyed()) {
      overlay.webContents.send('audio:loopback-pcm', chunk);
    }
  });
  loopback.on('error', (err) => {
    if (overlay && !overlay.isDestroyed()) {
      overlay.webContents.send('audio:loopback-error', String(err.message || err));
    }
  });
  loopback.start();
  return { ok: true };
});

ipcMain.handle('audio:stop-loopback', () => {
  if (loopback) {
    loopback.stop();
    loopback = null;
  }
  return { ok: true };
});

app.whenReady().then(createOverlay);

app.on('window-all-closed', () => {
  if (loopback) {
    loopback.stop();
  }
  app.quit();
});
