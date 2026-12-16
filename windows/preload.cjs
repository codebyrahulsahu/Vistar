const { contextBridge, ipcRenderer } = require('electron')
contextBridge.exposeInMainWorld('vistaarRelay', {
  fetchBytes: payload => ipcRenderer.invoke('relay:fetchBytes', payload),
  postBytes: payload => ipcRenderer.invoke('relay:postBytes', payload),
})
