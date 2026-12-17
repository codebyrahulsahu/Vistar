package com.vistaar.tv

import android.app.Activity
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.ContentValues
import android.content.Intent
import android.content.pm.ServiceInfo
import android.view.Surface
import android.media.MediaRecorder
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import java.io.File
import android.provider.MediaStore
import android.widget.Toast
import kotlin.math.min
import androidx.annotation.MainThread

/** Encodes only the player's video surface. MediaProjection is used for consent and optional playback audio. */
class PlayerRecordingService : Service() {
    companion object {
        const val START = "com.vistaar.mobile.record.START"
        const val STOP = "com.vistaar.mobile.record.STOP"
        const val CONSENT = "consent"
        const val WIDTH = "width"
        const val HEIGHT = "height"
        const val SOURCE = "video_surface"
        const val AUDIO = "audio"
        @Volatile var active = false
            private set
        @Volatile var startedAtElapsedMs = 0L
            private set
        private const val CHANNEL = "live_recording"
        private const val NOTICE = 80
    }

    private var projection: MediaProjection? = null
    private var frameSource: VideoSurfaceCapture? = null
    private var recorder: MediaRecorder? = null
    private var destination: Uri? = null
    private var videoFile: File? = null
    private var audioFile: File? = null
    private var audio: PlaybackAudio? = null
    private var wantedAudio = false
    private var started = false
    private var stopping = false
    private val projectionCallback = object : MediaProjection.Callback() {
        override fun onStop() { finishRecording() }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    @Suppress("DEPRECATION")
    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == STOP) { finishRecording(); return START_NOT_STICKY }
        if (Build.VERSION.SDK_INT < 29 || intent?.action != START) { stopSelf(); return START_NOT_STICKY }
        if (active || stopping) return START_NOT_STICKY
        try {
            val notificationManager = getSystemService(NotificationManager::class.java)
            notificationManager.createNotificationChannel(NotificationChannel(CHANNEL, "Live video recording", NotificationManager.IMPORTANCE_LOW))
            val stop = PendingIntent.getService(this, 0, Intent(this, javaClass).setAction(STOP), PendingIntent.FLAG_IMMUTABLE)
            val notification = Notification.Builder(this, CHANNEL)
                .setSmallIcon(android.R.drawable.presence_video_online)
                .setContentTitle("Vistaar is recording video")
                .setContentText("Tap Stop to save your recording")
                .setWhen(System.currentTimeMillis()).setShowWhen(true).setUsesChronometer(true)
                .setOngoing(true).addAction(Notification.Action.Builder(null, "Stop", stop).build()).build()
            startForeground(NOTICE, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION)
            val consent = intent.getParcelableExtra<Intent>(CONSENT) ?: error("Missing recording consent")
            val token = getSystemService(MediaProjectionManager::class.java).getMediaProjection(Activity.RESULT_OK, consent)
                ?: error("Screen capture unavailable")
            projection = token
            token.registerCallback(projectionCallback, Handler(Looper.getMainLooper()))
            val source = intent.getParcelableExtra<Surface>(SOURCE)?.takeIf { it.isValid } ?: error("Video output unavailable")
            val w = intent.getIntExtra(WIDTH, 1280).coerceAtLeast(2)
            val h = intent.getIntExtra(HEIGHT, 720).coerceAtLeast(2)
            val shortSide = min(w, h)
            val scale = min(1.0, min(1280.0 / maxOf(w, h), 720.0 / shortSide))
            val width = ((w * scale).toInt() and -2).coerceAtLeast(2)
            val height = ((h * scale).toInt() and -2).coerceAtLeast(2)
            val video = File.createTempFile("live-video-", ".mp4", cacheDir).also { videoFile = it }
            wantedAudio = intent.getBooleanExtra(AUDIO, false)
            if (wantedAudio) {
                val target = File.createTempFile("live-audio-", ".m4a", cacheDir).also { audioFile = it }
                audio = runCatching { PlaybackAudio(token, applicationInfo.uid, target) }.getOrNull()
            }
            val writer = if (Build.VERSION.SDK_INT >= 31) MediaRecorder(this) else MediaRecorder()
            recorder = writer
            writer.setVideoSource(MediaRecorder.VideoSource.SURFACE)
            writer.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
            writer.setVideoEncoder(MediaRecorder.VideoEncoder.H264)
            writer.setVideoSize(width, height)
            writer.setVideoFrameRate(24)
            writer.setVideoEncodingBitRate(4_000_000)
            writer.setOutputFile(video.absolutePath)
            writer.setOnErrorListener { _, _, _ -> finishRecording() }
            writer.prepare()
            val capture = VideoSurfaceCapture(source, writer.surface, width, height) {
                Handler(Looper.getMainLooper()).post { finishRecording() }
            }
            frameSource = capture
            writer.start()
            started = true
            startedAtElapsedMs = android.os.SystemClock.elapsedRealtime()
            active = true
            capture.start()
            runCatching { audio?.start() }
        } catch (_: Exception) {
            Toast.makeText(this, "Could not start video recording", Toast.LENGTH_SHORT).show()
            finishRecording()
        }
        return START_NOT_STICKY
    }

    @MainThread private fun finishRecording() {
        if (stopping) return
        stopping = true
        active = false
        startedAtElapsedMs = 0L
        val capture = frameSource.also { frameSource = null }
        if (capture != null) capture.stop { Handler(Looper.getMainLooper()).post { finalizeVideo() } }
        else finalizeVideo()
    }

    private fun finalizeVideo() {
        val saved = started && runCatching { recorder?.stop(); true }.getOrDefault(false)
        runCatching { recorder?.release() }; recorder = null
        val video = videoFile
        val sound = audioFile
        val capture = audio
        val token = projection
        token?.let { runCatching { it.unregisterCallback(projectionCallback) } }
        Thread {
            val hasAudio = runCatching { capture?.finish() == true }.getOrDefault(false)
            runCatching { token?.stop() }
            val stored = runCatching {
                if (saved && video != null) {
                    val values = ContentValues().apply {
                        put(MediaStore.Video.Media.DISPLAY_NAME, "Vistaar-${System.currentTimeMillis()}.mp4")
                        put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
                        put(MediaStore.Video.Media.RELATIVE_PATH, "Movies/Vistaar Recordings")
                        put(MediaStore.Video.Media.IS_PENDING, 1)
                    }
                    val uri = contentResolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values) ?: error("Storage unavailable")
                    destination = uri
                    if (hasAudio && sound != null) {
                        val fd = contentResolver.openFileDescriptor(uri, "rw") ?: error("Storage unavailable")
                        fd.use { combineRecording(video, sound, it.fileDescriptor) }
                    } else {
                        val output = contentResolver.openOutputStream(uri) ?: error("Storage unavailable")
                        output.use { out -> video.inputStream().use { it.copyTo(out) } }
                    }
                    contentResolver.update(uri, ContentValues().apply { put(MediaStore.Video.Media.IS_PENDING, 0) }, null, null) > 0
                } else false
            }.getOrDefault(false)
            if (!stored) destination?.let { runCatching { contentResolver.delete(it, null, null) } }
            video?.delete(); sound?.delete()
            Handler(Looper.getMainLooper()).post {
                Toast.makeText(this, when {
                    !stored -> "No video was saved"
                    wantedAudio && !hasAudio -> "Saved without audio to Movies → Vistaar Recordings"
                    else -> "Saved to Movies → Vistaar Recordings"
                }, Toast.LENGTH_LONG).show()
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
            }
        }.start()
    }

    override fun onDestroy() { finishRecording(); super.onDestroy() }
}
