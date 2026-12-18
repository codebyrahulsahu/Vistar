package com.vistaar.tv

import android.content.Context
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer

/**
 * Single-process player instance shared by PlayerActivity and VistaarPlaybackService.
 * The service owns its lifetime; Activities only attach their PlayerView.
 */
internal object PlaybackEngine {
    @Volatile
    private var sharedPlayer: ExoPlayer? = null

    @Synchronized
    fun getOrCreate(context: Context): ExoPlayer {
        sharedPlayer?.let { return it }
        val appContext = context.applicationContext
        val loadControl = DefaultLoadControl.Builder()
            .setBufferDurationsMs(15_000, 50_000, 1_000, 2_000)
            .build()
        return ExoPlayer.Builder(
            appContext,
            DefaultRenderersFactory(appContext).setEnableDecoderFallback(true)
        )
            .setLoadControl(loadControl)
            .build()
            .apply { setHandleAudioBecomingNoisy(true) }
            .also { sharedPlayer = it }
    }

    @Synchronized
    fun release() {
        sharedPlayer?.release()
        sharedPlayer = null
    }
}
