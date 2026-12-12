const { app, BrowserWindow, ipcMain } = require('electron');
const path = require('path');
const { LoopbackCapture } = require('./audio/loopback');

const BACKEND_WS_URL = process.env.SALES_HELPER_WS_URL || 'ws://localhost:8100/ws/call';
const FFMPEG_PATH = process.env.SALES_HELPER_FFMPEG || 'ffmpeg';
const isDev = !app.isPackaged && process.env.ELECTRON_DEV !== '0';

let mainWindow = null;
let loopback = null;

function createMainWindow() {
  mainWindow = new BrowserWindow({
    width: 1280,
    height: 800,
    minWidth: 960,
    minHeight: 640,
    backgroundColor: '#0b1220',
    title: 'Sales Helper',
    webPreferences: {
      preload: path.join(__dirname, 'preload.js'),
      contextIsolation: true,
      nodeIntegration: false,
      additionalArguments: [`--backend-ws-url=${BACKEND_WS_URL}`],
    },
  });

  if (isDev) {
    mainWindow.loadURL('http://127.0.0.1:5173');
    mainWindow.webContents.openDevTools({ mode: 'detach' });
  } else {
    mainWindow.loadFile(path.join(__dirname, '..', 'dist', 'index.html'));
  }

  mainWindow.on('closed', () => {
    mainWindow = null;
  });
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
    if (mainWindow && !mainWindow.isDestroyed()) {
      mainWindow.webContents.send('audio:loopback-pcm', chunk);
    }
  });
  loopback.on('error', (err) => {
    if (mainWindow && !mainWindow.isDestroyed()) {
      mainWindow.webContents.send('audio:loopback-error', String(err.message || err));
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

ipcMain.handle('app:get-config', () => ({
  backendWsUrl: BACKEND_WS_URL,
  platform: process.platform,
  version: app.getVersion(),
}));

app.whenReady().then(createMainWindow);

app.on('window-all-closed', () => {
  if (loopback) {
    loopback.stop();
    loopback = null;
  }
  app.quit();
});

app.on('activate', () => {
  if (BrowserWindow.getAllWindows().length === 0) {
    createMainWindow();
  }
});
