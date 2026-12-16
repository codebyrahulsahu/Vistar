interface RecordingFiles {
  begin(): Promise<void>
  append(bytes: ArrayBuffer): Promise<void>
  end(keep: boolean): Promise<string | null>
}

/** Capture only the active media element, never the desktop or microphone. */
export function liveRecording(video: HTMLVideoElement, files: RecordingFiles, notify: (text: string, active: boolean) => void) {
  let recorder: MediaRecorder | null = null
  let starting = false, saving = false, cancelStart = false, encrypted = false
  video.addEventListener('encrypted', () => { encrypted = true; stop() })
  function stop() {
    cancelStart = true
    if (recorder?.state === 'recording') recorder.stop()
  }
  async function toggle() {
    if (starting || saving) return
    if (recorder?.state === 'recording') { stop(); return }
    if (recorder) return
    if (encrypted || video.mediaKeys) { notify('This protected channel cannot be recorded.', false); return }
    if (video.readyState < HTMLMediaElement.HAVE_CURRENT_DATA) { notify('Wait for live playback to start.', false); return }
    const capture = (video as HTMLVideoElement & { captureStream?: () => MediaStream }).captureStream
    if (!capture) { notify('Live video recording is unavailable.', false); return }
    starting = true; cancelStart = false
    let opened = false, stream: MediaStream | undefined
    try {
      stream = capture.call(video)
      const tracks = stream.getTracks()
      if (!stream.getVideoTracks().length) throw new Error('No video track')
      const writer = new MediaRecorder(stream, { mimeType: 'video/webm', videoBitsPerSecond: 3_000_000 })
      await files.begin(); opened = true
      if (cancelStart || encrypted || video.mediaKeys) { await files.end(false); tracks.forEach(track => track.stop()); return }
      let queue = Promise.resolve(), pending = 0, bytes = 0, failed = false
      writer.ondataavailable = ({ data }) => {
        if (!data.size || failed) return
        pending += data.size
        if (pending > 32_000_000) { failed = true; stop(); return }
        queue = queue.then(async () => {
          if (!failed) { await files.append(await data.arrayBuffer()); bytes += data.size }
        }).catch(() => { failed = true; stop() }).finally(() => { pending -= data.size })
      }
      writer.onerror = () => { failed = true; stop() }
      writer.onstop = async () => {
        saving = true; recorder = null; tracks.forEach(track => track.stop())
        notify('Saving video…', false)
        try {
          await queue
          const name = await files.end(!failed && bytes > 0)
          notify(name ? `Saved to Videos → Vistaar Recordings: ${name}` : 'No video saved.', false)
        } catch { notify('Could not save video.', false) }
        finally { saving = false }
      }
      recorder = writer
      writer.start(500)
      notify('Recording live video', true)
    } catch {
      recorder = null
      stream?.getTracks().forEach(track => track.stop())
      if (opened) await files.end(false).catch(() => {})
      notify('This stream could not be recorded.', false)
    } finally { starting = false }
  }
  return { toggle, stop, newStream() { stop(); encrypted = false } }
}
