const { app, BrowserWindow, ipcMain, WebContentsView } = require('electron')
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
