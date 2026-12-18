package com.vistaar.tv

import android.content.Context
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer

/**
 * Process-wide playback owner. Activities attach/detach their own video surfaces;
 * the ExoPlayer itself survives the preview-to-fullscreen handoff and configuration changes.
 */
object SharedPlayback {
    data class PreviewHandoff(val channelId: Long, val cur: Program?, val nxt: Program?)

    @Volatile private var instance: ExoPlayer? = null
    /** Only an explicit user mute action changes this value; surfaces and channel changes never do. */
    @Volatile var mutedByUser: Boolean = false
        private set
    @Volatile private var mutePreferenceLoaded = false
    /** Preview-only mute state. It always starts muted and never changes the fullscreen preference. */
    @Volatile var previewMuted: Boolean = true
        private set

    @Synchronized
    fun setPreviewMuted(muted: Boolean, player: ExoPlayer? = instance) {
        previewMuted = muted
        player?.volume = if (muted) 0f else 1f
    }

    fun applyPreviewAudioState(player: ExoPlayer) {
        player.volume = if (previewMuted) 0f else 1f
    }

    @Synchronized
    private fun loadMutePreference() {
        if (mutePreferenceLoaded) return
        mutedByUser = Store.prefs.getBoolean("mutedByUser", false)
        mutePreferenceLoaded = true
    }

    @Synchronized
    fun setMutedByUser(muted: Boolean, player: ExoPlayer? = instance) {
        mutedByUser = muted
        mutePreferenceLoaded = true
        Store.prefs.edit().putBoolean("mutedByUser", muted).apply()
        player?.volume = if (muted) 0f else 1f
    }

    fun applyUserAudioState(player: ExoPlayer) {
        player.volume = if (mutedByUser) 0f else 1f
    }

    @Volatile private var previewChannelId: Long = -1L
    @Volatile private var previewResolved: Streams.Resolved? = null
    @Volatile var handoffPending: Boolean = false
        private set
    @Volatile var fullscreenOwnsPlayer: Boolean = false
        private set

    @Synchronized
    fun get(context: Context): ExoPlayer {
        loadMutePreference()
        instance?.let { return it }
        return ExoPlayer.Builder(
            context.applicationContext,
            DefaultRenderersFactory(context.applicationContext).setEnableDecoderFallback(true)
        ).setLoadControl(
            DefaultLoadControl.Builder().setBufferDurationsMs(15_000, 50_000, 1_000, 2_000).build()
        ).build().also { instance = it }
    }

    @Synchronized
    fun publishPreview(channel: Channel, resolved: Streams.Resolved) {
        previewChannelId = channel.id
        previewResolved = resolved
    }

    @Synchronized
    fun markHandoff(channelId: Long): Boolean {
        if (previewChannelId != channelId || previewResolved == null) return false
        handoffPending = true
        return true
    }

    @Synchronized
    fun claimPreview(channelId: Long): PreviewHandoff? {
        val resolved = previewResolved
        val result = if (handoffPending && previewChannelId == channelId && resolved != null)
            PreviewHandoff(channelId, resolved.cur, resolved.nxt) else null
        handoffPending = false
        fullscreenOwnsPlayer = result != null
        previewChannelId = -1L
        previewResolved = null
        return result
    }

    @Synchronized
    fun abandonHandoff() {
        handoffPending = false
        fullscreenOwnsPlayer = false
        previewChannelId = -1L
        previewResolved = null
    }

    @Synchronized
    fun releaseFullscreen() {
        fullscreenOwnsPlayer = false
        handoffPending = false
        previewChannelId = -1L
        previewResolved = null
    }

    @Synchronized
    fun clearPreview() {
        if (handoffPending || fullscreenOwnsPlayer) return
        previewChannelId = -1L
        previewResolved = null
    }
}
