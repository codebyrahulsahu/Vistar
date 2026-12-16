const { contextBridge, ipcRenderer } = require('electron')
contextBridge.exposeInMainWorld('recorderFiles', {
  begin: () => ipcRenderer.invoke('begin-region-recording'),
  append: data => ipcRenderer.invoke('append-region-recording', data),
  end: keep => ipcRenderer.invoke('end-region-recording', keep),
})
