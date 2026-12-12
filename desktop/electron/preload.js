const { contextBridge, ipcRenderer } = require('electron');

const wsArg = process.argv.find((arg) => arg.startsWith('--backend-ws-url='));

contextBridge.exposeInMainWorld('salesHelper', {
  backendWsUrl: wsArg ? wsArg.slice('--backend-ws-url='.length) : 'ws://localhost:8100/ws/call',
  platform: process.platform,
  getConfig: () => ipcRenderer.invoke('app:get-config'),
  startLoopback: () => ipcRenderer.invoke('audio:start-loopback'),
  stopLoopback: () => ipcRenderer.invoke('audio:stop-loopback'),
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
});
