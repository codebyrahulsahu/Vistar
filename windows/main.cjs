const { app, BrowserWindow, ipcMain, WebContentsView, screen } = require('electron')
const { mkdir, open, rename, unlink } = require('node:fs/promises')
const { randomUUID } = require('node:crypto')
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
  let recording = null, openingRecording = false
  async function endRecording(keep) {
    const current = recording
    if (!current) return null
    recording = null
    try {
      await current.file.close()
      if (keep) { await rename(current.temp, current.destination); return current.name }
    } finally { await unlink(current.temp).catch(() => {}) }
    return null
  }
  win.on('closed', () => endRecording(false).catch(() => {}))
  ipcMain.handle('begin-live-recording', async event => {
    assertLocal(event)
    if (recording || openingRecording) throw new Error('A recording is already open')
    openingRecording = true
    try {
      const folder = join(app.getPath('videos'), 'Vistaar Recordings')
      await mkdir(folder, { recursive: true })
      const name = `Vistaar-${new Date().toISOString().replace(/[:.]/g, '-')}-${randomUUID().slice(0, 8)}.webm`
      const destination = join(folder, name), temp = `${destination}.partial`
      const file = await open(temp, 'wx')
      if (win.isDestroyed()) { await file.close(); await unlink(temp); throw new Error('Window closed') }
      recording = { file, name, temp, destination, busy: false }
    } finally { openingRecording = false }
  })
  ipcMain.handle('append-live-recording', async (event, data) => {
    assertLocal(event)
    const current = recording
    if (!current || current.busy || !(data instanceof ArrayBuffer) || !data.byteLength || data.byteLength > 16_000_000) throw new Error('Invalid recording chunk')
    current.busy = true
    try { await current.file.writeFile(Buffer.from(data)) }
    finally { current.busy = false }
  })
  ipcMain.handle('end-live-recording', (event, keep) => {
    assertLocal(event)
    if (recording?.busy) throw new Error('Recording still writing')
    return endRecording(keep === true)
  })
  ipcMain.handle('resize-home-window', (event, action) => {
    assertLocal(event)
    if (!['smaller', 'larger', 'reset'].includes(action)) throw new Error('Invalid window size action')
    if (win.isFullScreen()) return
    if (win.isMaximized()) win.unmaximize()
    const bounds = win.getBounds()
    const area = screen.getDisplayMatching(bounds).workArea
    const factor = action === 'smaller' ? 0.85 : 1.15
    const width = Math.min(area.width, Math.max(700, action === 'reset' ? 1280 : Math.round(bounds.width * factor)))
    const height = Math.min(area.height, Math.max(450, action === 'reset' ? 800 : Math.round(bounds.height * factor)))
    win.setBounds({ width, height,
      x: Math.min(area.x + area.width - width, Math.max(area.x, Math.round(bounds.x + (bounds.width - width) / 2))),
      y: Math.min(area.y + area.height - height, Math.max(area.y, Math.round(bounds.y + (bounds.height - height) / 2))),
    })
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
