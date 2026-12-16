const { contextBridge, ipcRenderer } = require('electron');

const wsArg = process.argv.find((arg) => arg.startsWith('--backend-ws-url='));
const DEFAULT_PROD_WS = 'ws://176.108.247.210/ws/call';

contextBridge.exposeInMainWorld('salesHelper', {
  backendWsUrl: wsArg ? wsArg.slice('--backend-ws-url='.length) : DEFAULT_PROD_WS,
  platform: process.platform,
  getConfig: () => ipcRenderer.invoke('app:get-config'),
  checkUpdate: () => ipcRenderer.invoke('app:check-update'),
  installUpdate: () => ipcRenderer.invoke('app:install-update'),
  onUpdate: (handler) => {
    const listener = (_event, payload) => handler(payload);
    ipcRenderer.on('app:update', listener);
    return () => ipcRenderer.removeListener('app:update', listener);
  },
  setOverlayVisible: (visible) => ipcRenderer.invoke('overlay:set-visible', visible),
  overlayState: (state) => ipcRenderer.send('overlay:state', state),
  onOverlayRate: (handler) => {
    const listener = (_event, payload) => handler(payload);
    ipcRenderer.on('overlay:rate', listener);
    return () => ipcRenderer.removeListener('overlay:rate', listener);
  },
  listProjects: () => ipcRenderer.invoke('projects:list'),
  startLoopback: () => ipcRenderer.invoke('audio:start-loopback'),
  stopLoopback: () => ipcRenderer.invoke('audio:stop-loopback'),
  ensureFfmpeg: () => ipcRenderer.invoke('audio:ensure-ffmpeg'),
  onLoopbackPcm: (handler) => {
    const listener = (_event, chunk) => handler(chunk);
    ipcRenderer.on('audio:loopback-pcm', listener);
    return () => ipcRenderer.removeListener('audio:loopback-pcm', listener);
  },
  onLoopbackError: (handler) => {
    const listener = (_event, message) => handler(message);
    ipcRenderer.on('audio:loopback-error', listener);
    return () => ipcRenderer.removeListener('audio:loopback-error', listener);
  },
  onFfmpegProgress: (handler) => {
    const listener = (_event, payload) => handler(payload);
    ipcRenderer.on('audio:ffmpeg-progress', listener);
    return () => ipcRenderer.removeListener('audio:ffmpeg-progress', listener);
  },
});
