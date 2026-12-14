const { app, BrowserWindow, ipcMain, desktopCapturer, session } = require('electron');
const path = require('path');
const { LoopbackCapture } = require('./audio/loopback');
const { ensureFfmpeg, findReadyFfmpeg } = require('./audio/ensureFfmpeg');
const { setupAutoUpdater } = require('./updater');

// Production: one public port :80 (nginx → backend). Direct :8100 hangs from many clients.
const DEFAULT_PROD_WS = 'ws://176.108.247.210/ws/call';
const BACKEND_WS_URL =
  process.env.SALES_HELPER_WS_URL ||
  (app.isPackaged ? DEFAULT_PROD_WS : 'ws://localhost:8100/ws/call');
const FFMPEG_PATH = process.env.SALES_HELPER_FFMPEG || 'ffmpeg';
const isDev = !app.isPackaged && process.env.ELECTRON_DEV !== '0';

let mainWindow = null;
let loopback = null;
let updaterApi = null;
let lastUpdateEvent = { status: 'idle', message: '' };
let ensuringFfmpeg = null;

function sendFfmpegProgress(payload) {
  if (mainWindow && !mainWindow.isDestroyed()) {
    mainWindow.webContents.send('audio:ffmpeg-progress', payload);
  }
}

async function resolveFfmpegForCapture() {
  if (ensuringFfmpeg) {
    return ensuringFfmpeg;
  }
  ensuringFfmpeg = (async () => {
    const ready = findReadyFfmpeg(FFMPEG_PATH);
    if (ready) {
      return { ok: true, ffmpegPath: ready, downloaded: false };
    }
    return ensureFfmpeg({
      preferred: FFMPEG_PATH,
      feedBase: httpBaseFromWs(BACKEND_WS_URL),
      onProgress: (percent, message) => sendFfmpegProgress({ percent, message }),
    });
  })();
  try {
    return await ensuringFfmpeg;
  } finally {
    ensuringFfmpeg = null;
  }
}

function sendUpdateEvent(payload) {
  lastUpdateEvent = payload || lastUpdateEvent;
  if (mainWindow && !mainWindow.isDestroyed()) {
    mainWindow.webContents.send('app:update', lastUpdateEvent);
  }
}

function httpBaseFromWs(wsUrl) {
  try {
    const u = new URL(String(wsUrl || DEFAULT_PROD_WS).replace(/^ws/i, 'http'));
    const local = u.hostname === 'localhost' || u.hostname === '127.0.0.1';
    if (local && !u.port) {
      u.port = '8100';
    }
    // Remote packaged app: stay on :80 (empty port) — same host as WS.
    if (!local) {
      u.port = '';
    }
    return `${u.protocol}//${u.host}`;
  } catch {
    return 'http://176.108.247.210';
  }
}

async function fetchProjectsJson() {
  const base = httpBaseFromWs(BACKEND_WS_URL);
  const url = `${base}/api/projects`;
  const controller = new AbortController();
  const timer = setTimeout(() => controller.abort(), 12000);
  try {
    const response = await fetch(url, {
      headers: { Accept: 'application/json' },
      signal: controller.signal,
    });
    if (!response.ok) {
      throw new Error(`projects ${response.status}`);
    }
    const data = await response.json();
    return Array.isArray(data) ? data : [];
  } finally {
    clearTimeout(timer);
  }
}

function installSystemAudioLoopbackHandler() {
  // Native Windows/Linux loopback — no ffmpeg WASAPI (upstream ffmpeg has no wasapi indev).
  session.defaultSession.setDisplayMediaRequestHandler((request, callback) => {
    desktopCapturer
      .getSources({ types: ['screen'] })
      .then((sources) => {
        if (!sources.length) {
          callback({});
          return;
        }
        callback({ video: sources[0], audio: 'loopback' });
      })
      .catch(() => callback({}));
  }, { useSystemPicker: false });
}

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

ipcMain.handle('audio:ensure-ffmpeg', async () => resolveFfmpegForCapture());

ipcMain.handle('audio:start-loopback', async () => {
  if (process.platform !== 'win32') {
    return { ok: false, reason: 'not_windows' };
  }
  if (loopback) {
    return { ok: true, already: true };
  }

  const ensured = await resolveFfmpegForCapture();
  if (!ensured.ok) {
    return { ok: false, reason: ensured.reason || 'ffmpeg_missing' };
  }

  loopback = new LoopbackCapture({ ffmpegPath: ensured.ffmpegPath });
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
  const ready = await loopback.startAndWait(4000);
  if (!ready.ok) {
    try {
      loopback.stop();
    } catch {
      // ignore
    }
    loopback = null;
    return {
      ok: false,
      reason: ready.reason || 'loopback_failed',
      ffmpegPath: ready.ffmpegPath,
      device: ready.device,
    };
  }
  return {
    ok: true,
    ffmpegPath: ready.ffmpegPath,
    pending: Boolean(ready.pending),
    device: ready.device,
    downloadedFfmpeg: Boolean(ensured.downloaded),
  };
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
  update: lastUpdateEvent,
}));

ipcMain.handle('app:check-update', async () => {
  if (!updaterApi) {
    return { ok: false, error: 'updater_unavailable' };
  }
  try {
    await updaterApi.check();
    return { ok: true };
  } catch (err) {
    return { ok: false, error: String(err?.message || err) };
  }
});

ipcMain.handle('app:install-update', () => {
  if (!updaterApi) {
    return { ok: false, error: 'updater_unavailable' };
  }
  updaterApi.install();
  return { ok: true };
});

ipcMain.handle('projects:list', async () => {
  try {
    const projects = await fetchProjectsJson();
    return { ok: true, projects };
  } catch (err) {
    return { ok: false, error: String(err?.message || err), projects: [] };
  }
});

app.whenReady().then(() => {
  installSystemAudioLoopbackHandler();
  createMainWindow();
  updaterApi = setupAutoUpdater({
    backendWsUrl: BACKEND_WS_URL,
    send: sendUpdateEvent,
  });
});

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
