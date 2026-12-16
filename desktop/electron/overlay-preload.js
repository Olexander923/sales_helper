const { contextBridge, ipcRenderer } = require('electron');

contextBridge.exposeInMainWorld('overlayApi', {
  onState: (handler) => {
    const listener = (_event, state) => handler(state);
    ipcRenderer.on('overlay:state', listener);
    return () => ipcRenderer.removeListener('overlay:state', listener);
  },
  rate: (tipId, value) => ipcRenderer.send('overlay:rate', { tipId, value }),
  hide: () => ipcRenderer.send('overlay:hide'),
});
