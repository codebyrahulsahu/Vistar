const video = document.querySelector('video')
const preview = document.querySelector('#previewCanvas')
const previewButton = document.querySelector('#preview')
const start = document.querySelector('#start')
const stop = document.querySelector('#stop')
const status = document.querySelector('#status')
const ctx = preview.getContext('2d')
let screenStream, recorder, origin, area, frame, timer, countdown
let active = false
function cleanup() {
  clearInterval(frame); clearTimeout(timer); clearInterval(countdown)
  screenStream?.getTracks().forEach(track => track.stop())
  screenStream = null; video.srcObject = null; area = null; origin = null
  preview.hidden = true; previewButton.disabled = false; start.disabled = stop.disabled = true
  active = false
}
previewButton.onclick = async () => {
  previewButton.disabled = true
  try {
    screenStream = await navigator.mediaDevices.getDisplayMedia({ video: true, audio: false })
    screenStream.getVideoTracks()[0].addEventListener('ended', () => {
      if (recorder?.state === 'recording') recorder.stop()
      else { cleanup(); status.textContent = 'Screen capture ended.' }
    })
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
start.onclick = () => {
  if (active || !area || !screenStream) return
  active = true; start.disabled = previewButton.disabled = true
  const [x,y,w,h] = area
  const canvas = document.createElement('canvas')
  const scale = Math.min(1, 1920 / w, 1080 / h)
  canvas.width = Math.max(2, Math.floor(w * scale) & ~1); canvas.height = Math.max(2, Math.floor(h * scale) & ~1)
  const output = canvas.getContext('2d', { alpha: false })
  const draw = () => output.drawImage(video, x,y,w,h, 0,0,canvas.width,canvas.height)
  let cropped
  try {
    draw(); cropped = canvas.captureStream(24)
    recorder = new MediaRecorder(cropped, { mimeType: 'video/webm', videoBitsPerSecond: 3_000_000 })
    const chunks = []; let bytes = 0
    recorder.ondataavailable = event => {
      if (!event.data.size) return
      chunks.push(event.data); bytes += event.data.size
      if (bytes >= 60_000_000 && recorder.state === 'recording') recorder.stop()
    }
    recorder.onerror = () => { cropped.getTracks().forEach(track => track.stop()); cleanup(); status.textContent = 'Recording failed.' }
    recorder.onstop = async () => {
      cropped.getTracks().forEach(track => track.stop()); cleanup(); previewButton.disabled = true; status.textContent = 'Preparing recording…'
      try {
        const saved = await window.recorderFiles.save(await new Blob(chunks, { type: 'video/webm' }).arrayBuffer())
        status.textContent = saved ? 'Recording saved.' : 'Save cancelled.'
      } catch { status.textContent = 'Could not save the recording.' }
      finally { previewButton.disabled = false }
    }
    recorder.start(500)
    // Keep capture scheduling active even if the recorder window is minimized.
    frame = setInterval(draw, 1000/24)
    const began = Date.now()
    const showTime = () => { status.textContent = `Recording · ${Math.floor((Date.now()-began)/1000)} s. Return here to stop and save.` }
    countdown = setInterval(showTime, 1000); showTime()
    timer = setTimeout(() => stop.click(), 120_000)
    stop.disabled = false
  } catch { cropped?.getTracks().forEach(track => track.stop()); cleanup(); status.textContent = 'Could not start recording.' }
}
stop.onclick = () => { if (recorder?.state === 'recording') recorder.stop() }
