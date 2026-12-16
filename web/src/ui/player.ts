import { liveRecording } from '../live-recording'
import { forwardTarget, rewindTarget } from '../rewind'
import { Catalog } from '../catalog'
import { clear, h, icon } from '../dom'
import { focused, focusFirst, setFocus } from '../nav/focus'
import { Platform } from '../platform'
import { Engine, resolve, resolveCatchup, type Resolved } from '../playback'
import { Store } from '../store'
import { GENRES, type Channel, type Program } from '../types'
import { Free } from '../free'
import { App, askSignIn, dialog, type Name, type Screen } from './app'
import { Session, authFailed } from '../api'
import { fmtTime, langName, liveBadge, logoBox, progressBar } from './widgets'

/** Full-screen playback: info overlay, channel zapping with neighbour prefetch, quality/audio sheet, error card. Port of PlayerActivity. */

interface Params { id: string; list?: 'jio' | 'free' | 'hd' | 'favs'; chs?: Channel[]; from?: { name: Name; params?: any }; replay?: Program }

let closeFloatingPlayer: (() => void) | null = null

export function playerScreen(p: Params): Screen {
  closeFloatingPlayer?.()
  const want = p.id
  let channels: Channel[] = p.chs && p.chs.length ? p.chs : p.list === 'favs' ? Catalog.favourites() : (want[0] === 'f' ? Catalog.freeChannels() : Catalog.playableChannels()).filter((c) => p.list !== 'hd' || c.hd)
  let index = channels.findIndex((c) => c.id === want)
  // Zapping (Up/Down) changes [index] without ever touching p.from -- if the viewer leaves on a channel they
  // zapped to, not the one they entered on, the return params still need to point at it, or the list they came
  // from would focus the stale entry channel instead. The field name differs per destination screen (home's
  // focusId/focusRow, the browser tabs' focusId, favourites' focus, the guide's id), so patch whichever is there.
  const leave = () => {
    const cid = channels[index] ? channels[index].id : want
    const params = p.from && p.from.params ? { ...p.from.params } : undefined
    if (params) { if ('focusId' in params) params.focusId = cid; else if ('focus' in params) params.focus = cid; else if ('id' in params) params.id = cid }
    App.go(p.from ? p.from.name : 'home', params)
  }
  if (index < 0) { setTimeout(leave, 0); return { el: h('div', { class: 'screen player' }) } }

  const video = h('video', { playsinline: true }) as HTMLVideoElement
  const engine = new Engine(video, false)
  const ready = new Map<string, Resolved>()
  let gen = 0, retries = 0, lastId = '', program: Program | null = null, upcoming: Program | null = null
  let replay: Program | null = p.replay || null
  let hideTimer = 0, tickTimer = 0, aspect = 0
  const ASPECTS: Array<[string, string]> = [['contain', 'Fit'], ['cover', 'Zoom'], ['fill', 'Stretch']]
  let panelOpen = false, errorShown = false, floating = false
  let attachFloatingVideo: (() => void) | null = null

  function backToChannels() {
    if (!Platform.isWindows || replay || errorShown || video.readyState < HTMLMediaElement.HAVE_CURRENT_DATA) { leave(); return }
    const title = channels[index].name
    const close = h('button', { class: 'floating-live-close', type: 'button', title: 'Close floating player', 'aria-label': 'Close floating player', onclick: dismiss }, '×')
    const caption = h('div', { class: 'floating-live-caption' }, title)
    const expand = h('button', { class: 'floating-live-expand', type: 'button', title: 'Return to full screen', 'aria-label': 'Return to full screen', onclick: restore }, '⤢')
    const mini = h('section', { class: 'floating-live', 'aria-label': `Floating live player: ${title}`, ondblclick: (event: MouseEvent) => {
      if (!(event.target as HTMLElement).closest('button')) restore()
    } }, caption, expand, close)
    document.body.appendChild(mini)
    // Keep the very same video and playback engine so the live stream does not reload.
    const moveBefore = (mini as HTMLElement & { moveBefore?: (node: Node, before: Node) => void }).moveBefore
    if (moveBefore) moveBefore.call(mini, video, caption)
    else mini.insertBefore(video, caption)
    floating = true
    closeFloatingPlayer = dismiss
    const previousErrorHandler = engine.onError
    engine.onError = () => { caption.textContent = 'Stream interrupted'; engine.stop() }
    leave()

    function restore() {
      if (closeFloatingPlayer !== dismiss) return
      closeFloatingPlayer = null
      floating = false
      engine.onError = previousErrorHandler
      attachFloatingVideo = () => {
        const target = el as HTMLElement & { moveBefore?: (node: Node, before: Node | null) => void }
        if (target.moveBefore) target.moveBefore(video, el.firstChild)
        else el.prepend(video)
        mini.remove()
      }
      App.go('player', { ...p, id: channels[index].id }, screen)
      if (!document.fullscreenElement) document.documentElement.requestFullscreen().catch(() => {})
    }

    function dismiss() {
      if (closeFloatingPlayer !== dismiss) return
      closeFloatingPlayer = null
      gen++; engine.stop(); mini.remove()
    }
  }

  // ---- overlay
  const logoSlot = h('span'), chName = h('div', { class: 'chn' }), chNum = h('div', { class: 'chnum' })
  const star = h('span', { class: 'a', style: { marginLeft: '16px', color: 'var(--accent)' } }, icon('star', 26))
  const ptitle = h('div', { class: 'ptitle' }), pmeta = h('span'), tStart = h('span'), tEnd = h('span')
  const bar = progressBar(0)
  const timeRow = h('div', { class: 'ptime' }, tStart, bar, tEnd)
  const ctl = (ic: string, label: string | null, click: () => void) => h('div', { class: 'btn' + (label ? '' : ' round'), f: true, onclick: click }, icon(ic, 24), label)
  const favB = ctl('starO', 'Favourite', () => { Catalog.toggleFav(channels[index].id); labels(); bump() })
  const qualB = ctl('quality', 'Quality', () => openQuality())
  const audB = ctl('audio', 'Audio', () => openAudio())
  const aspB = ctl('aspect', 'Fit', () => { aspect = (aspect + 1) % ASPECTS.length; video.style.objectFit = ASPECTS[aspect][0]; labels(); bump() })
  const guideB = ctl('guide', 'Guide', () => {
    const c = channels[index]
    // carry the *current* channel/replay state back, not the stale params this screen was opened with -- otherwise Back
    // from Guide can recreate the player with a channel or catch-up programme the viewer already left.
    App.go('guide', { id: c.id, from: { name: 'player', params: { ...p, id: c.id, replay: replay || undefined } } })
  })
  const recordStatus = h('span', { class: 'live-record-status', role: 'status' })
  const recordDot = h('span', { class: 'live-record-dot hide' }, '● REC')
  const recordFiles = (window as any).vistaarLiveRecording
  const recordButton = recordFiles ? ctl('play', 'Record video', () => { if (!replay) recording?.toggle() }) : null
  const recording = recordFiles && liveRecording(video, recordFiles, (message, active) => {
    recordStatus.textContent = message
    recordDot.classList.toggle('hide', !active)
    if (recordButton) recordButton.lastChild!.textContent = active ? 'Stop recording' : 'Record video'
  })
  const recorderRow = recordButton ? h('div', { class: 'ctl live-record-row' }, recordButton, recordStatus) : null
  const controls = h('div', { class: 'ctl' }, favB, Platform.isWindows ? null : qualB, audB, aspB, guideB)
  const seekNotice = h('span', { class: 'seek-notice', role: 'status' })
  const liveOffset = h('span', { class: 'seek-notice' })
  const edge = () => video.seekable.length ? video.seekable.end(video.seekable.length - 1) : null
  function seek(target: number | null) {
    seekNotice.textContent = ''
    if (target === null) seekNotice.textContent = 'No seekable video available in that direction.'
    else {
      try { video.currentTime = target }
      catch { seekNotice.textContent = 'This stream cannot seek right now.' }
    }
    bump()
  }
  const rewindB = ctl('left', 'Back 10 seconds', () => seek(rewindTarget(video.currentTime, video.seekable)))
  const forwardB = ctl('right', 'Forward 10 seconds', () => seek(forwardTarget(video.currentTime, video.seekable)))
  const liveB = ctl('play', 'Go Live', () => {
    const end = edge()
    if (replay) { tune(index); return }
    seek(end === null ? null : Math.max(video.seekable.start(video.seekable.length - 1), end - 1))
  })
  function updateSeek() {
    const end = edge()
    const behind = end === null ? 0 : Math.max(0, Math.round(end - video.currentTime))
    liveOffset.textContent = replay || end === null ? '' : behind <= 3 ? 'Live edge' : `${behind}s behind live`
    rewindB.setAttribute('aria-disabled', String(rewindTarget(video.currentTime, video.seekable) === null))
    forwardB.setAttribute('aria-disabled', String(forwardTarget(video.currentTime, video.seekable) === null))
    liveB.setAttribute('aria-disabled', String(!replay && (end === null || behind <= 3)))
  }
  for (const event of ['timeupdate', 'progress', 'loadedmetadata', 'loadstart']) video.addEventListener(event, updateSeek)
  video.addEventListener('loadstart', () => { seekNotice.textContent = '' })
  const seekControls = h('div', { class: 'ctl seek-controls' }, rewindB, forwardB, liveB, liveOffset, seekNotice)
  const mobileFrame = h('div', { class: 'mobile-video-frame' }, video)
  const mobileInfoTitle = h('div', { class: 'mobile-info-title' })
  const mobileInfoMeta = h('div', { class: 'mobile-info-meta' })
  const mobileBrowseList = h('div', { class: 'mobile-browse-list' })
  let mobileLocked = false
  let mobileLandscapeLock: HTMLElement | null = null
  const mobileControl = (name: string, label: string, click: (event: Event) => void, extra = '') => h('button', {
    class: `mobile-control ${extra}`.trim(), type: 'button', 'aria-label': label,
    onclick: (event: Event) => { event.stopPropagation(); click(event) },
  }, icon(name, 24), label ? h('span', null, label) : null)
  const mobileIconButton = (name: string, label: string, click: (event: Event) => void, extra = '') => h('button', {
    class: `mobile-icon-control ${extra}`.trim(), type: 'button', 'aria-label': label, title: label,
    onclick: (event: Event) => { event.stopPropagation(); click(event) },
  }, icon(name, 24))
  const menuLock = h('button', { class: 'mobile-menu-item', type: 'button', onclick: (event: Event) => {
    event.stopPropagation(); mobileLocked = !mobileLocked; mobileMenu.classList.add('hide'); mobileControls.classList.toggle('locked', mobileLocked)
    menuLock.textContent = mobileLocked ? 'Unlock controls' : 'Lock controls'
    if (mobileLandscapeLock) { mobileLandscapeLock.lastChild!.textContent = mobileLocked ? 'Unlock' : 'Lock'; mobileLandscapeLock.setAttribute('aria-label', mobileLocked ? 'Unlock controls' : 'Lock controls') }
  } }, 'Lock controls')
  const mobileMenu = h('div', { class: 'mobile-menu hide' }, menuLock)
  const mobileMenuButton = mobileIconButton('more', 'More options', (event) => { event.stopPropagation(); mobileMenu.classList.toggle('hide') })
  const mobilePlay = mobileIconButton('play', 'Play', () => { if (video.paused) video.play().catch(() => {}); else video.pause() }, 'mobile-play')
  const mobileBackPortrait = mobileIconButton('down', 'Back to channels', () => backToChannels(), 'mobile-back-portrait')
  const mobileBackLandscape = mobileIconButton('left', 'Back to channels', () => backToChannels(), 'mobile-back-landscape')
  const mobileAudio = mobileIconButton('audio', 'Audio options', () => openAudio(), 'mobile-audio')
  const mobileTopTitle = h('span', { class: 'mobile-top-title' })
  const mobileTopNumber = h('span', { class: 'mobile-top-number' })
  const mobileTop = h('div', { class: 'mobile-topbar' },
    h('div', { class: 'mobile-top-left' }, mobileBackPortrait, mobileBackLandscape, h('div', { class: 'mobile-top-copy' }, h('div', { class: 'mobile-top-heading' }, mobileTopTitle, mobileTopNumber), h('div', { class: 'mobile-top-live' }, h('span', { class: 'mobile-provider' }, 'V Vistaar'), h('span', { class: 'mobile-live-dot' }, '●'), h('span', null, 'LIVE')))),
    h('div', { class: 'mobile-top-right' }, mobileAudio, mobileMenuButton, mobileMenu))
  const mobileCenter = h('div', { class: 'mobile-center-controls' },
    mobileIconButton('rewind10', 'Rewind 10 seconds', () => seek(rewindTarget(video.currentTime, video.seekable)), 'mobile-skip'),
    mobilePlay,
    mobileIconButton('forward10', 'Forward 10 seconds', () => seek(forwardTarget(video.currentTime, video.seekable)), 'mobile-skip'))
  const mobileControls = h('div', { class: 'mobile-controls hide' }, mobileTop, mobileCenter)
  function toggleMobileFullscreen() {
    try {
      if (document.fullscreenElement) document.exitFullscreen?.()?.catch(() => {})
      else (document.documentElement as any).requestFullscreen?.()?.catch(() => {})
    } catch { /* Fullscreen is not supported by every mobile browser. */ }
  }
  const mobileRecord = mobileControl('record', 'Record', () => { if (!replay) recording?.toggle() }, 'mobile-record')
  const mobileActions = h('div', { class: 'mobile-actions' },
    h('div', { class: 'mobile-action-left' },
      mobileControl('broadcast', 'Go Live', () => liveB.click()),
      mobileRecord,
      mobileLandscapeLock = mobileControl('lock', 'Lock', () => {
        mobileLocked = !mobileLocked; mobileControls.classList.toggle('locked', mobileLocked)
        mobileLandscapeLock!.lastChild!.textContent = mobileLocked ? 'Unlock' : 'Lock'
        mobileLandscapeLock!.setAttribute('aria-label', mobileLocked ? 'Unlock controls' : 'Lock controls')
      }, 'mobile-landscape-lock')),
    h('div', { class: 'mobile-action-right' },
      mobileIconButton('fullscreen', 'Fullscreen', () => toggleMobileFullscreen(), 'mobile-portrait-fullscreen'),
      mobileControl('fullscreen', 'Fullscreen', () => toggleMobileFullscreen(), 'mobile-landscape-fullscreen'),
      mobileControl('aspect', 'Fit / Zoom', () => aspB.click(), 'mobile-landscape-fit')))
  const mobileDetails = h('div', { class: 'mobile-details' },
    h('div', { class: 'mobile-details-heading' }, mobileInfoTitle, liveBadge()), mobileInfoMeta)
  const mobileBrowse = h('section', { class: 'mobile-browse' }, h('h2', null, 'Browse Channels'), mobileBrowseList)
  function mobileCategory(ch: Channel): string { return ch.url ? Free.catName(ch.lang) : (GENRES.find(([id]) => id === ch.cat)?.[1] || 'Other') }
  function mobileCategoryKey(ch: Channel): string { return ch.url ? `free:${Free.catName(ch.lang)}` : `jio:${ch.cat}` }
  function renderMobileBrowse() {
    if (!mobileBrowseList) return
    const ch = channels[index]
    if (!ch) return
    const category = mobileCategoryKey(ch)
    const matches = Catalog.allFor(ch).filter((candidate) => mobileCategoryKey(candidate) === category)
    clear(mobileBrowseList)
    matches.forEach((candidate) => {
      const card = h('button', { class: 'mobile-browse-card', type: 'button', 'aria-label': `Play ${Catalog.label(candidate)}`, onclick: (event: Event) => {
        event.stopPropagation()
        const sameCategory = Catalog.allFor(candidate).filter((item) => mobileCategoryKey(item) === mobileCategoryKey(candidate))
        if (sameCategory.length) { channels = sameCategory; index = Math.max(0, channels.findIndex((item) => item.id === candidate.id)); tune(index) }
      } }, logoBox(candidate, 54), h('span', null, Catalog.label(candidate)))
      mobileBrowseList.appendChild(card)
    })
  }
  function updateMobileChannel() {
    const ch = channels[index]
    if (!ch) return
    const title = Catalog.label(ch)
    mobileTopTitle.textContent = title
    mobileTopNumber.textContent = ` · ${Catalog.numberOf(ch)}/${Catalog.allFor(ch).length}`
    mobileInfoTitle.textContent = title
    mobileInfoMeta.textContent = `${Catalog.numberOf(ch)}/${Catalog.allFor(ch).length} · ${mobileCategory(ch)} · V Vistaar`
    renderMobileBrowse()
  }
  mobileFrame.addEventListener('click', () => {
    if (mobileLocked) return
    if (mobileControls.classList.contains('hide')) reveal(false)
    else hideHud()
  })
  video.addEventListener('play', () => { mobilePlay.innerHTML = ''; mobilePlay.appendChild(icon('pause', 30)); mobilePlay.setAttribute('aria-label', 'Pause') })
  video.addEventListener('pause', () => { mobilePlay.innerHTML = ''; mobilePlay.appendChild(icon('play', 30)); mobilePlay.setAttribute('aria-label', 'Play') })
  const live = liveBadge()
  const hud = h('div', { class: 'hud hide' },
    h('div', { class: 'grad' }),
    h('div', { class: 'btn small close', f: true, onclick: backToChannels }, icon('left', 22), 'Back to channels'),
    h('div', { class: 'info' },
      h('div', { class: 'ch' }, logoSlot, h('div', null, chName, chNum), star),
      ptitle, h('div', { class: 'pmeta' }, live, pmeta), timeRow, seekControls, controls, recorderRow,
      h('div', { class: 'tip' }, '▲ ▼ show the guide, then change channel   ·   OK controls   ·   Back to leave')))

  // ---- panel + error
  const panelTitle = h('h3'), panelList = h('div')
  const panel = h('div', { class: 'panel hide' }, panelTitle, panelList)
  const errTitle = h('h2'), errMsg = h('p')
  let retryTimer = 0, bufferingTimer = 0, stalls = 0
  function saveReport() {
    // Deliberate allowlist: no channel names, stream URLs, credentials or raw error strings.
    const report = { mode: replay ? 'catch-up' : 'live', chrome: Platform.chromium,
      mediaErrorCode: video.error?.code ?? null, readyState: video.readyState, retries,
      bufferingEvents: stalls, online: navigator.onLine, automaticQuality: engine.autoLevel }
    const url = URL.createObjectURL(new Blob([JSON.stringify(report, null, 2)], { type: 'application/json' }))
    const link = h('a', { href: url, download: 'vistaar-playback-report.json' })
    document.body.appendChild(link); link.click(); link.remove()
    window.setTimeout(() => URL.revokeObjectURL(url), 1000)
  }
  const reportB = ctl('warning', 'Save playback report', saveReport)
  const retryB = h('div', { class: 'btn', f: true, onclick: () => { hideError(); retries = 0; replay ? tuneReplay(replay) : tune(index) } }, 'Try again')
  const errCard = h('div', { class: 'errcard hide' }, h('div', { class: 'wi' }, icon('warning', 56)), errTitle, errMsg,
    h('div', { class: 'bs' }, retryB, reportB, h('div', { class: 'btn', f: true, onclick: () => leave() }, 'Back to channels')))
  const loading = h('div', { style: { position: 'absolute', right: '96px', top: Platform.isWindows ? '112px' : '70px', fontSize: '22px', color: 'var(--text2)' } })

  // Always-visible back affordance for a mouse user: the HUD's own "Back to channels" button only shows while the
  // HUD is revealed (mousemove/click, or a remote key), so without this a desktop viewer who lets the mouse sit
  // still for 7s has no visible way out of a playing channel.
  const deskBack = Platform.isWindows
    ? h('div', { class: 'btn small close deskback', f: true, onclick: backToChannels }, icon('left', 22), 'Back to channels')
    : null

  const fullscreen = Platform.isWindows ? h('button', {
    class: 'btn small desk-fullscreen', type: 'button', f: true,
    onclick: () => {
      const action = document.fullscreenElement ? document.exitFullscreen() : document.documentElement.requestFullscreen()
      action.catch(() => {})
    },
  }, 'Full screen') : null
  const desktopQuality = Platform.isWindows ? h('button', {
    class: 'btn small', type: 'button', f: true, 'aria-label': 'Video quality',
    onclick: () => {
      if (errorShown) return
      if (panelOpen && panelTitle.textContent === 'Video quality') closePanel()
      else { reveal(true); openQuality() }
    },
  }, icon('quality', 24), 'Quality') : null
  const desktopPlayerTools = Platform.isWindows ? h('div', { class: 'desk-player-tools' }, desktopQuality, fullscreen) : null
  function playerShortcuts(event: KeyboardEvent) {
    if (panelOpen || errorShown || event.repeat || event.ctrlKey || event.altKey || event.metaKey || (event.target as HTMLElement)?.closest('input, textarea, button, [contenteditable]')) return
    if (event.code === 'Space') { event.preventDefault(); event.stopImmediatePropagation(); if (video.paused) video.play().catch(() => {}); else video.pause() }
    else if (event.key.toLowerCase() === 'f') { event.preventDefault(); fullscreen?.click() }
  }
  const updateFullscreenButton = () => {
    if (fullscreen) fullscreen.textContent = !!document.fullscreenElement ? 'Exit full screen' : 'Full screen'
  }

  const el = h('div', { class: 'screen player' }, mobileFrame, mobileControls, mobileActions, mobileDetails, mobileBrowse, hud, loading, panel, errCard, deskBack, desktopPlayerTools, recordDot)

  const MAX_RETRIES = 4
  let playbackStarted = false, stableSince = 0
  const markPlaying = () => { clearTimeout(bufferingTimer); loading.textContent = ''; stableSince = Date.now() }
  video.addEventListener('timeupdate', () => { if (stableSince && Date.now() - stableSince > 30000) retries = 0 })
  video.addEventListener('playing', markPlaying)
  video.addEventListener('waiting', () => {
    clearTimeout(bufferingTimer)
    if (!playbackStarted || video.paused || errorShown) return
    stableSince = 0; stalls++
    bufferingTimer = window.setTimeout(() => { if (!video.paused && !errorShown) loading.textContent = 'Buffering…' }, 500)
  })
  engine.onFirstFrame = () => { playbackStarted = true; markPlaying(); Catalog.clearBad(channels[index].id) }
  engine.onTracks = () => labels()
  engine.onError = () => {
    if (retryTimer || errorShown) return
    ready.delete(channels[index].id)
    if (retries < MAX_RETRIES) {
      retries++
      clearTimeout(bufferingTimer)
      loading.textContent = navigator.onLine ? `Reconnecting… (${retries}/${MAX_RETRIES})` : 'Offline · waiting to reconnect…'
      setMeta('Reconnecting…'); reveal(true)
      const pr = replay
      retryTimer = window.setTimeout(() => { retryTimer = 0; pr ? tuneReplay(pr) : tune(index) }, Math.min(8000, 1000 * 2 ** (retries - 1)))
    } else {
      if (!replay) Catalog.markBad(channels[index].id)
      showError(replay ? 'Catch-up unavailable' : 'Playback interrupted', 'Check your connection, then try again or switch channels.')
    }
  }
  function resumeOnline() {
    if (!retryTimer) return
    clearTimeout(retryTimer); retryTimer = 0
    replay ? tuneReplay(replay) : tune(index)
  }

  // ---- hud
  const hudOn = () => !hud.classList.contains('hide')
  function reveal(sticky: boolean) {
    clearTimeout(hideTimer); hud.classList.remove('hide'); hud.style.opacity = '1'
    mobileControls.classList.remove('hide'); mobileActions.classList.remove('hide')
    clearInterval(tickTimer); tickTimer = window.setInterval(progress, 15000)
    if (!sticky) hideTimer = window.setTimeout(hideHud, 7000)
  }
  function hideHud() { if (!panelOpen && !errorShown) { hud.classList.add('hide'); mobileControls.classList.add('hide'); mobileActions.classList.add('hide'); mobileMenu.classList.add('hide'); setFocus(null) } }
  function bump() { if (hudOn() && !panelOpen) { clearTimeout(hideTimer); hideTimer = window.setTimeout(hideHud, 7000) } }
  function progress() {
    if (replay) { const d = video.duration; (bar.firstChild as HTMLElement).style.width = (d > 0 ? Math.max(0, Math.min(1, video.currentTime / d)) : 0) * 100 + '%'; return }
    const pr = program; if (!pr) return; (bar.firstChild as HTMLElement).style.width = Math.max(0, Math.min(1, (Date.now() - pr.start) / Math.max(1, pr.end - pr.start))) * 100 + '%'
  }
  function setMeta(s: string) { pmeta.textContent = s }
  function labels() {
    const ch = channels[index]
    live.textContent = replay ? 'CATCH UP' : 'LIVE'
    const fav = Catalog.isFav(ch.id)
    favB.lastChild!.textContent = fav ? 'Favourited' : 'Favourite'
    favB.firstChild!.parentNode!.replaceChild(icon(fav ? 'star' : 'starO', 24), favB.firstChild!)
    star.style.display = fav ? '' : 'none'
    const hh = engine.levelHeight
    const qualityLabel = 'Quality: ' + (engine.autoLevel ? (hh ? `Auto (${hh}p)` : 'Auto') : hh ? `${hh}p` : 'Manual')
    qualB.lastChild!.textContent = qualityLabel
    if (desktopQuality) desktopQuality.lastChild!.textContent = qualityLabel
    aspB.lastChild!.textContent = ASPECTS[aspect][1]
    ;(guideB as HTMLElement).style.display = ch.url ? 'none' : ''
    audB.style.display = ch.url ? 'none' : ''
  }
  function showLoading() {
    recording?.newStream()
    if (recorderRow) recorderRow.classList.toggle('hide', !!replay)
    clearTimeout(retryTimer); retryTimer = 0
    clearTimeout(bufferingTimer); playbackStarted = false; stableSince = 0
    engine.stop()
    updateSeek()
    const ch = channels[index]
    clear(logoSlot); logoSlot.appendChild(logoBox(ch, 64)); chName.textContent = Catalog.label(ch); chNum.textContent = String(Catalog.numberOf(ch))
    updateMobileChannel()
    ptitle.textContent = Catalog.label(ch); setMeta('Loading…'); tStart.textContent = tEnd.textContent = ''; (bar.firstChild as HTMLElement).style.width = '0%'
    labels(); reveal(true); loading.textContent = retries ? 'Reconnecting…' : 'Loading…'
  }
  function showInfo(focusControls = false) {
    const ch = channels[index]
    clear(logoSlot); logoSlot.appendChild(logoBox(ch, 64)); chName.textContent = Catalog.label(ch); chNum.textContent = String(Catalog.numberOf(ch))
    ptitle.textContent = program ? program.title : Catalog.label(ch)
    setMeta([langName(ch.lang), ch.hd ? 'HD' : '', program ? 'Until ' + fmtTime(program.end) : '', upcoming ? 'Next: ' + upcoming.title : ''].filter(Boolean).join('  ·  '))
    tStart.textContent = program ? fmtTime(program.start) : ''; tEnd.textContent = program ? fmtTime(program.end) : ''
    timeRow.style.visibility = program ? '' : 'hidden'; progress(); labels(); reveal(false)
    if (focusControls) setFocus(desktopQuality || qualB)
  }

  // ---- panel (quality / audio)
  function openPanel(title: string, items: Array<{ label: string; sub: string; checked: boolean }>, pick: (i: number) => void) {
    panelTitle.textContent = title; clear(panelList)
    items.forEach((it, i) => panelList.appendChild(h('div', { class: 'popt', f: true, onclick: () => pick(i) }, h('div', { class: 'l' }, h('div', { class: 'a1 p' }, it.label), it.sub ? h('div', { class: 'a2 s' }, it.sub) : null), it.checked ? icon('check', 26) : null)))
    clearTimeout(hideTimer); panelOpen = true; panel.classList.remove('hide')
    const sel = Math.max(0, items.findIndex((x) => x.checked))
    setFocus(panelList.children[sel] as HTMLElement)
  }
  function closePanel() { panelOpen = false; panel.classList.add('hide'); if (hudOn()) { setFocus(desktopQuality || qualB); bump() } }
  function openQuality() {
    const lv = engine.levels()
    if (lv.length < 2) {
      openPanel('Video quality', [{ label: engine.levelHeight ? `${engine.levelHeight}p` : 'Default quality',
        sub: video.readyState < HTMLMediaElement.HAVE_METADATA ? 'Wait for the channel to load, then check again.' : 'This channel only provides one quality.', checked: true }], closePanel)
      return
    }
    const auto = engine.autoLevel
    const selected = engine.fixedLevel
    const items = [{ label: 'Auto (recommended)', sub: engine.levelHeight ? `Adapts to your connection · currently ${engine.levelHeight}p` : 'Adapts to your connection', checked: auto }]
      .concat(lv.map(l => {
        const bitrate = l.bitrate ? `${(l.bitrate / 1e6).toFixed(1)} Mbps` : ''
        return { label: l.height ? `${l.height}p` : bitrate || 'Alternate quality', sub: l.height ? bitrate : '', checked: !auto && selected === l.index }
      }))
    openPanel('Video quality', items, (i) => { engine.setLevel(i === 0 ? -1 : lv[i - 1].index); closePanel(); labels() })
  }
  function openAudio() {
    const au = engine.audios()
    if (au.length < 1) { setMeta('No alternative audio tracks on this channel'); reveal(false); return }
    openPanel('Audio', au.map((a) => ({ label: a.name, sub: '', checked: a.selected })), (i) => { const a = au[i]; if (a.key) Store.setAudioPref(channels[index].id, a.key); engine.setAudio(a.index); closePanel() })
  }

  function showError(t: string, m: string) {
    clearTimeout(bufferingTimer); loading.textContent = ''
    errorShown = true; errTitle.textContent = t; errMsg.textContent = m; errCard.classList.remove('hide'); clearTimeout(hideTimer); hud.classList.add('hide'); mobileControls.classList.add('hide'); mobileActions.classList.add('hide'); panel.classList.add('hide'); panelOpen = false
    setFocus(retryB)
  }
  function hideError() { errorShown = false; errCard.classList.add('hide') }

  // ---- playback
  async function tune(i: number) {
    index = (i + channels.length) % channels.length
    const ch = channels[index]; const g = ++gen
    if (ch.id !== lastId) { retries = 0; aspect = aspect } // new channel: fresh retry budget
    hideError(); lastId = ch.id; program = null; upcoming = null; replay = null
    showLoading()
    try {
      const cached = ready.get(ch.id); ready.delete(ch.id)
      const r = cached && Date.now() - cached.at < 90_000 ? cached : await resolve(ch)
      if (g !== gen) return
      program = r.cur; upcoming = r.nxt; Catalog.pushRecent(ch.id)
      engine.load(ch, r)
      showInfo()
      prefetch(index + 1); prefetch(index - 1)
    } catch (e) {
      if (g !== gen) return
      const msg = String((e as Error).message || '')
      if (!ch.url && Session.expired) { showError('Session expired', 'Sign in again to watch your Jio channels.'); askSignIn(); return }
      showError('Channel unavailable', (ch.url ? `${ch.name} can't be played right now. Free streams go offline often, so try another channel.`
        : authFailed(e) ? 'Couldn’t renew your Jio session. Check your connection and try again.'
        : `${ch.name} can't be played right now. It may not be part of your plan, or the broadcaster is off air.`) + '\n(' + msg.slice(0, 90) + ')')
    }
  }
  /** Plays a past programme's catch-up stream on the current channel, instead of resolving what's live. */
  async function tuneReplay(pr: Program) {
    const ch = channels[index]; const g = ++gen
    if (ch.id !== lastId) { retries = 0; aspect = aspect }
    hideError(); lastId = ch.id; program = pr; upcoming = null; replay = pr
    showLoading()
    try {
      const r = await resolveCatchup(ch, pr)
      if (g !== gen) return
      engine.load(ch, r)
      showInfo()
      prefetch(index + 1); prefetch(index - 1)
    } catch (e) {
      if (g !== gen) return
      showError('Catch-up unavailable', pr.title + " can't be played back right now. Try watching live instead.")
    }
  }
  /** Zaps to channel index [i]; while watching catch-up, asks first so an accidental press can't lose the viewer's place. */
  function zap(i: number) { if (replay) dialog('Switch to live TV?', "You'll leave this catch-up programme.", 'Cancel', 'Switch', () => tune(i)); else tune(i) }
  /** Warms the next/previous Jio channel so a channel change doesn't wait on two round trips. */
  function prefetch(i: number) {
    const ch = channels[(i + channels.length) % channels.length]
    const hit = ready.get(ch.id)
    if (ch.url || (hit && Date.now() - hit.at < 60_000)) return
    ready.forEach((v, k) => { if (Date.now() - v.at > 90_000) ready.delete(k) })
    resolve(ch).then((r) => ready.set(ch.id, r)).catch(() => {})
  }

  if (replay) tuneReplay(replay); else tune(index)

  const screen: Screen = {
    el,
    mount() {
      attachFloatingVideo?.(); attachFloatingVideo = null
      if (!Platform.isWindows && window.innerWidth <= 900) { document.body.classList.add('mobile-player'); (window as any).__fitVistaarCanvas?.(); Catalog.onChange = updateMobileChannel }
      window.addEventListener('online', resumeOnline)
      if (Platform.isWindows) document.addEventListener('keydown', playerShortcuts, true)
      document.addEventListener('fullscreenchange', updateFullscreenButton)
      video.style.objectFit = ASPECTS[aspect][0]
      // The HUD (with the "Back to channels" button) only shows on a remote key press; a mouse has no such thing,
      // so without this a desktop viewer has no way back out of a playing channel at all.
      if (Platform.isWindows) { el.onmousemove = () => reveal(false); el.onclick = () => { if (!hudOn()) showInfo(true) } }
    },
    unmount() {
      recording?.stop()
      if (document.body.classList.contains('mobile-player')) { Catalog.onChange = null; document.body.classList.remove('mobile-player'); (window as any).__fitVistaarCanvas?.() }
      window.removeEventListener('online', resumeOnline)
      document.removeEventListener('keydown', playerShortcuts, true)
      clearTimeout(retryTimer); clearTimeout(bufferingTimer)
      document.removeEventListener('fullscreenchange', updateFullscreenButton)
      if (Platform.isWindows && document.fullscreenElement) document.exitFullscreen().catch(() => {})
      gen++
      if (!floating) engine.stop()
      clearTimeout(hideTimer); clearInterval(tickTimer)
    },
    onBack() {
      if (panelOpen) { closePanel(); return true }
      if (errorShown) { leave(); return true }
      if (hudOn()) { clearTimeout(hideTimer); hideHud(); return true }
      backToChannels(); return true
    },
    onKey(a) {
      if (panelOpen || errorShown) return false // let the sheet / error buttons handle focus
      bump()
      if (a.type === 'chUp') { zap(index - 1); return true }
      if (a.type === 'chDown') { zap(index + 1); return true }
      if (a.type === 'dir' && (a.dir === 'up' || a.dir === 'down')) { // first press shows what is on; the next one changes channel
        if (!hudOn()) { showInfo(); return true }
        zap(index + (a.dir === 'up' ? -1 : 1)); return true
      }
      if (a.type === 'ok') { if (!hudOn() || !focused() || !el.contains(focused())) { showInfo(true); return true } return false }
      if (a.type === 'dir' && !hudOn()) { showInfo(true); return true }
      return false
    },
  }
  return screen
}
