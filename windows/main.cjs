const { app, BrowserWindow, ipcMain, WebContentsView, desktopCapturer, dialog, screen } = require('electron')
const { writeFile } = require('node:fs/promises')
const { join } = require('node:path')
const { pathToFileURL } = require('node:url')
const relay = require('./relay.cjs')
const entry = join(__dirname, '..', 'web', 'dist', 'index.html')
const trustedURL = pathToFileURL(entry).href

app.whenReady().then(() => {
  const win = new BrowserWindow({
    title: 'Vistaar', width: 1280, height: 800, backgroundColor: '#101018',
    autoHideMenuBar: true,
    webPreferences: { preload: join(__dirname, 'preload.cjs'), sandbox: true, contextIsolation: true, nodeIntegration: false },
  })
  win.webContents.on('will-navigate', event => event.preventDefault())
  win.webContents.setWindowOpenHandler(() => ({ action: 'deny' }))
  win.webContents.session.setPermissionRequestHandler((_contents, _permission, callback) => callback(false))
  let youtube = null, youtubeOnHome = false, youtubeFullscreen = false
  const layoutYouTube = () => {
    if (!youtube) return
    const [width, height] = win.getContentSize()
    const x = youtubeFullscreen || youtubeOnHome ? 0 : 260
    const y = !youtubeFullscreen && youtubeOnHome ? Math.ceil(width * 100 / 1920) : 0
    youtube.setBounds({ x, y, width: Math.max(0, width - x), height: Math.max(0, height - y) })
  }
  const closeYouTube = () => {
    if (!youtube) return
    const view = youtube
    youtube = null
    if (youtubeFullscreen) { youtubeFullscreen = false; win.setFullScreen(false) }
    win.contentView.removeChildView(view)
    view.webContents.close()
  }
  win.setMinimumSize(700, 450)
  win.on('resize', layoutYouTube)
  win.on('enter-full-screen', layoutYouTube)
  win.on('leave-full-screen', layoutYouTube)
  win.on('close', closeYouTube)
  const assertLocal = event => {
    if (event.sender !== win.webContents || event.senderFrame !== win.webContents.mainFrame || event.senderFrame.url !== trustedURL) throw new Error('Untrusted desktop caller')
  }
  const recorderPath = join(__dirname, 'recorder.html')
  const recorderURL = pathToFileURL(recorderPath).href
  let recorderWindow = null
  win.on('close', () => recorderWindow?.close())
  ipcMain.handle('open-region-recorder', event => {
    assertLocal(event)
    if (recorderWindow) { recorderWindow.show(); recorderWindow.focus(); return }
    const panel = new BrowserWindow({ width: 920, height: 720, autoHideMenuBar: true,
      webPreferences: { partition: 'vistaar-region-recorder', preload: join(__dirname, 'recorder-preload.cjs'),
        sandbox: true, contextIsolation: true, nodeIntegration: false, backgroundThrottling: false } })
    recorderWindow = panel
    panel.setContentProtection(true)
    const wc = panel.webContents
    wc.setWindowOpenHandler(() => ({ action: 'deny' }))
    wc.on('will-navigate', event => event.preventDefault())
    wc.session.setDisplayMediaRequestHandler(async (request, callback) => {
      if (recorderWindow !== panel || request.frame !== wc.mainFrame || request.frame.url !== recorderURL || !request.userGesture || request.audioRequested) { callback({}); return }
      try {
        const sources = await desktopCapturer.getSources({ types: ['screen'], thumbnailSize: { width: 0, height: 0 } })
        const primary = sources.find(source => source.display_id === String(screen.getPrimaryDisplay().id)) || (sources.length === 1 ? sources[0] : null)
        callback(primary && recorderWindow === panel ? { video: primary } : {})
      } catch { callback({}) }
    })
    const recorderSession = wc.session
    panel.on('closed', () => { recorderWindow = null; recorderSession.setDisplayMediaRequestHandler(null) })
    return panel.loadFile(recorderPath)
  })
  ipcMain.handle('save-region-recording', async (event, data) => {
    const panel = recorderWindow
    if (!panel || event.sender !== panel.webContents || event.senderFrame !== panel.webContents.mainFrame || event.senderFrame.url !== recorderURL) throw new Error('Untrusted recorder caller')
    if (!(data instanceof ArrayBuffer) || !data.byteLength || data.byteLength > 65_000_000) throw new Error('Invalid recording size')
    const result = await dialog.showSaveDialog(panel, { defaultPath: 'Vistaar-recording.webm', filters: [{ name: 'WebM video', extensions: ['webm'] }] })
    if (result.canceled || !result.filePath) return false
    await writeFile(result.filePath, Buffer.from(data))
    return true
  })
  ipcMain.handle('minimize-window', event => { assertLocal(event); win.minimize() })
  ipcMain.handle('close-youtube', event => { assertLocal(event); closeYouTube() })
  ipcMain.handle('open-youtube', async (event, home) => {
    assertLocal(event)
    if (youtube) return
    // Remote content runs as a separate sandboxed view, without the Vistaar preload or session.
    const view = new WebContentsView({ webPreferences: {
      partition: 'persist:youtube', sandbox: true, contextIsolation: true, nodeIntegration: false,
    } })
    const contents = view.webContents
    const allowed = raw => {
      try { const url = new URL(raw); return url.protocol === 'https:' && url.hostname === 'www.youtube.com' }
      catch { return false }
    }
    contents.setWindowOpenHandler(() => ({ action: 'deny' }))
    const canFullscreen = (source, permission, origin) => source === contents && permission === 'fullscreen' && allowed(origin)
    contents.session.setPermissionCheckHandler(canFullscreen)
    contents.session.setPermissionRequestHandler((source, permission, callback, details) =>
      callback(canFullscreen(source, permission, details.requestingUrl)))
    contents.on('enter-html-full-screen', () => {
      if (view !== youtube) return
      youtubeFullscreen = true
      if (!win.isFullScreen()) win.setFullScreen(true)
      layoutYouTube()
    })
    contents.on('leave-html-full-screen', () => {
      if (view !== youtube) return
      youtubeFullscreen = false
      if (win.isFullScreen()) win.setFullScreen(false)
      layoutYouTube()
    })
    const denyDownload = event => event.preventDefault()
    const session = contents.session
    session.on('will-download', denyDownload)
    contents.once('destroyed', () => session.removeListener('will-download', denyDownload))
    for (const name of ['will-navigate', 'will-redirect']) {
      contents.on(name, (event, url) => { if (!allowed(event.url ?? url)) event.preventDefault() })
    }
    youtubeOnHome = home === true
    youtube = view
    win.contentView.addChildView(view)
    layoutYouTube()
    try { await contents.loadURL('https://www.youtube.com/') }
    catch (error) { if (youtube === view) { closeYouTube(); throw error } }
  })
  for (const method of ['fetchBytes', 'postBytes']) {
    ipcMain.handle(`relay:${method}`, (event, payload) => {
      assertLocal(event)
      return new Promise(resolve => relay[method](payload, resolve))
    })
  }
  win.loadFile(entry)
})
app.on('window-all-closed', () => app.quit())
