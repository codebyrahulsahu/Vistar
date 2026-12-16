const video = document.querySelector('video')
const preview = document.querySelector('#previewCanvas')
const previewButton = document.querySelector('#preview')
const start = document.querySelector('#start')
const stop = document.querySelector('#stop')
const status = document.querySelector('#status')
const minutes = document.querySelector('#minutes')
const audio = document.querySelector('#audio')
const ctx = preview.getContext('2d')
let screenStream, recorder, origin, area, frame, countdown
let active = false
function cleanup() {
  clearInterval(frame); clearInterval(countdown)
  screenStream?.getTracks().forEach(track => track.stop())
  screenStream = null; video.srcObject = null; area = null; origin = null
  preview.hidden = true; previewButton.disabled = false; start.disabled = stop.disabled = true
  active = false; audio.disabled = minutes.disabled = false
}
previewButton.onclick = async () => {
  previewButton.disabled = audio.disabled = true
  try {
    screenStream = await navigator.mediaDevices.getDisplayMedia({ video: true, audio: audio.checked })
    screenStream.getVideoTracks()[0].addEventListener('ended', () => {
      if (recorder?.state === 'recording') recorder.stop()
      else { cleanup(); status.textContent = 'Screen capture ended.' }
    })
    if (audio.checked && !screenStream.getAudioTracks().length) { cleanup(); status.textContent = 'System audio is unavailable. Turn it off to record video only.'; return }
    video.srcObject = screenStream
    await video.play()
    preview.width = video.videoWidth; preview.height = video.videoHeight
    ctx.drawImage(video, 0, 0)
    preview.hidden = false
    status.textContent = 'Drag a rectangle on the preview to select the area.'
    previewButton.disabled = false
    previewButton.textContent = 'Refresh preview'
  } catch { cleanup(); status.textContent = 'Could not capture the primary screen.' }
}
const getPreview = previewButton.onclick
previewButton.onclick = () => { cleanup(); return getPreview() }
function point(event) {
  const bounds = preview.getBoundingClientRect()
  return [Math.round(Math.max(0, Math.min(1, (event.clientX - bounds.left) / bounds.width)) * preview.width), Math.round(Math.max(0, Math.min(1, (event.clientY - bounds.top) / bounds.height)) * preview.height)]
}
preview.onpointerdown = event => {
  if (active || !screenStream || event.button !== 0) return
  preview.setPointerCapture(event.pointerId); origin = point(event); area = null; start.disabled = true
}
preview.onpointermove = event => {
  if (!origin) return
  const [x,y] = point(event), [ox,oy] = origin
  area = [Math.min(x,ox), Math.min(y,oy), Math.abs(x-ox) & ~1, Math.abs(y-oy) & ~1]
  ctx.drawImage(video, 0, 0)
  ctx.strokeStyle = '#52d5ff'; ctx.lineWidth = Math.max(3, preview.width / 260); ctx.strokeRect(...area)
}
preview.onpointerup = () => {
  origin = null
  start.disabled = !area || area[2] < 16 || area[3] < 16
  if (!start.disabled) status.textContent = `Selected ${area[2]} × ${area[3]} pixels.`
}
preview.onpointercancel = () => { origin = null; area = null; start.disabled = true }
start.onclick = async () => {
  if (active || !area || !screenStream) return
  const limit = minutes.valueAsNumber
  if (!minutes.validity.valid || !Number.isFinite(limit) || limit < 0) { status.textContent = 'Enter a valid time limit, or 0 for no limit.'; return }
  active = true; start.disabled = previewButton.disabled = minutes.disabled = true
  const [x,y,w,h] = area
  const canvas = document.createElement('canvas')
  const scale = Math.min(1, 1920 / w, 1080 / h)
  canvas.width = Math.max(2, Math.floor(w * scale) & ~1); canvas.height = Math.max(2, Math.floor(h * scale) & ~1)
  const output = canvas.getContext('2d', { alpha: false })
  const draw = () => output.drawImage(video, x,y,w,h, 0,0,canvas.width,canvas.height)
  let cropped, opened = false
  try {
    opened = await window.recorderFiles.begin()
    if (!opened) {
      active = false; start.disabled = previewButton.disabled = minutes.disabled = false
      status.textContent = 'Save cancelled. Start again to choose a file.'; return
    }
    if (!screenStream) throw new Error('Screen capture ended')
    draw(); cropped = canvas.captureStream(24)
    screenStream.getAudioTracks().forEach(track => cropped.addTrack(track))
    recorder = new MediaRecorder(cropped, { mimeType: 'video/webm', videoBitsPerSecond: 3_000_000 })
    let writes = Promise.resolve(), pendingBytes = 0, failed = false
    recorder.ondataavailable = event => {
      const size = event.data.size
      if (!size || failed) return
      pendingBytes += size
      if (pendingBytes > 32_000_000) { failed = true; stop.click(); return }
      writes = writes.then(async () => {
        if (!failed) await window.recorderFiles.append(await event.data.arrayBuffer())
      }).catch(() => { failed = true; stop.click() }).finally(() => { pendingBytes -= size })
    }
    recorder.onerror = () => { failed = true; stop.click() }
    recorder.onstop = async () => {
      cropped.getTracks().forEach(track => track.stop()); cleanup(); previewButton.disabled = audio.disabled = true
      status.textContent = 'Finalizing recording…'
      try {
        await writes
        const saved = await window.recorderFiles.end(!failed)
        status.textContent = saved ? 'Recording saved.' : 'Recording could not be saved. Check available disk space.'
      } catch { status.textContent = 'Could not save the recording.' }
      finally { previewButton.disabled = audio.disabled = false }
    }
    recorder.start(500)
    frame = setInterval(draw, 1000/24)
    const began = Date.now()
    const showTime = () => {
      const elapsed = Date.now() - began
      status.textContent = `Recording · ${Math.floor(elapsed/1000)} s${limit === 0 ? '' : ` / ${limit} min`}.`
      if (limit > 0 && elapsed >= limit * 60_000) stop.click()
    }
    stop.disabled = false
    countdown = setInterval(showTime, 250); showTime()
  } catch {
    cropped?.getTracks().forEach(track => track.stop()); cleanup()
    if (opened) await window.recorderFiles.end(false).catch(() => {})
    status.textContent = 'Could not start recording.'
  }
}
stop.onclick = () => { if (recorder?.state === 'recording') recorder.stop() }
