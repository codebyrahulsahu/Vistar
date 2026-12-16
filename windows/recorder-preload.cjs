const { contextBridge, ipcRenderer } = require('electron')
contextBridge.exposeInMainWorld('recorderFiles', { save: data => ipcRenderer.invoke('save-region-recording', data) })
