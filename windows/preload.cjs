const { contextBridge, ipcRenderer } = require('electron')
contextBridge.exposeInMainWorld('vistaarRelay', {
  fetchBytes: payload => ipcRenderer.invoke('relay:fetchBytes', payload),
  postBytes: payload => ipcRenderer.invoke('relay:postBytes', payload),
})

contextBridge.exposeInMainWorld('vistaarDesktop', { openYouTube: () => ipcRenderer.invoke('open-youtube'), closeYouTube: () => ipcRenderer.invoke('close-youtube') })
