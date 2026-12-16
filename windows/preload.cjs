const { contextBridge, ipcRenderer } = require('electron')
contextBridge.exposeInMainWorld('vistaarRelay', {
  fetchBytes: payload => ipcRenderer.invoke('relay:fetchBytes', payload),
  postBytes: payload => ipcRenderer.invoke('relay:postBytes', payload),
})

contextBridge.exposeInMainWorld('vistaarDesktop', { resizeHome: action => ipcRenderer.invoke('resize-home-window', action), minimize: () => ipcRenderer.invoke('minimize-window'), openYouTube: home => ipcRenderer.invoke('open-youtube', home === true), closeYouTube: () => ipcRenderer.invoke('close-youtube') })

contextBridge.exposeInMainWorld('vistaarLiveRecording', {
  begin: () => ipcRenderer.invoke('begin-live-recording'),
  append: data => ipcRenderer.invoke('append-live-recording', data),
  end: keep => ipcRenderer.invoke('end-live-recording', keep),
})
