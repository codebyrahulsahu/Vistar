package com.vistaar.tv

import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService

/**
 * Owns the app-wide live playback engine.
 *
 * Player screens must attach a PlayerView to the session's player/controller rather
 * than constructing a second ExoPlayer. The service keeps playback alive when an
 * Activity is recreated or the app is backgrounded.
 */
class VistaarPlaybackService : MediaSessionService() {

    private var mediaSession: MediaSession? = null

    override fun onCreate() {
        super.onCreate()

        val player = PlaybackEngine.getOrCreate(this)

        mediaSession = MediaSession.Builder(this, player).build()
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? {
        return mediaSession
    }

    override fun onTaskRemoved(rootIntent: android.content.Intent?) {
        val player = mediaSession?.player
        if (player == null || !player.playWhenReady || player.mediaItemCount == 0) {
            stopSelf()
        }
    }

    override fun onDestroy() {
        mediaSession?.run {
            release()
        }
        mediaSession = null
        PlaybackEngine.release()
        super.onDestroy()
    }
}
