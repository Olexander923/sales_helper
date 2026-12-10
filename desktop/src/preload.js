const { contextBridge } = require('electron');

const wsArg = process.argv.find((arg) => arg.startsWith('--backend-ws-url='));

contextBridge.exposeInMainWorld('salesHelper', {
  backendWsUrl: wsArg ? wsArg.slice('--backend-ws-url='.length) : 'ws://localhost:8100/ws/call',
});
