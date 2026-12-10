const { app, BrowserWindow, screen } = require('electron');
const path = require('path');

const BACKEND_WS_URL = process.env.SALES_HELPER_WS_URL || 'ws://localhost:8100/ws/call';

function createOverlay() {
  const { workArea } = screen.getPrimaryDisplay();
  const width = 380;
  const height = 300;

  const overlay = new BrowserWindow({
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

  // Stay above Zoiper and full-screen CRM windows.
  overlay.setAlwaysOnTop(true, 'screen-saver');
  overlay.loadFile(path.join(__dirname, 'overlay.html'));
}

app.whenReady().then(createOverlay);

app.on('window-all-closed', () => app.quit());
