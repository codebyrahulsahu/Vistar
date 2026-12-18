package com.vistaar.tv

import android.app.Activity
import android.os.Handler
import android.os.Looper
import android.view.TextureView
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.VideoSize
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.AspectRatioFrameLayout
import java.util.concurrent.Executors

/**
 * Muted, low-resolution live picture for the preview panel. Starts after the focus has rested on a channel for a moment,
 * stays invisible until the first frame, and falls back to the artwork on any error. Release it in onPause: many TVs have one decoder.
 */
class PreviewPlayer(private val a: Activity, private val maxWidth: Int = 854, private val maxHeight: Int = 480, private val releaseOnError: Boolean = false) {
    val view = AspectRatioFrameLayout(a).apply { resizeMode = AspectRatioFrameLayout.RESIZE_MODE_ZOOM; alpha = 0f }
    private val tv = TextureView(a).also { view.addView(it) }
    private val ui = Handler(Looper.getMainLooper())
    private val pool = Executors.newSingleThreadExecutor()
    private var player: ExoPlayer? = SharedPlayback.get(a)
    private var muted = SharedPlayback.mutedByUser
    fun setMuted(value: Boolean) { muted = value; SharedPlayback.setMutedByUser(muted, player) }
    @Volatile private var gen = 0
    private var wait: Runnable? = null
    private var current: Channel? = null
    private var live = 0 // generation of the channel now loaded; the listener outlives single channels
    private var previewListener: Player.Listener? = null

    /** Shows [ch] after [DWELL_MS] unless another call comes first. */
    fun show(ch: Channel) {
        stop()
        val g = gen
        wait = Runnable {
            pool.execute {
                if (g != gen) return@execute
                val r = try { Streams.resolve(ch) } catch (_: Exception) { return@execute }
                a.runOnUiThread { if (g == gen && !a.isFinishing) begin(ch, r, g) }
            }
        }.also { ui.postDelayed(it, DWELL_MS) }
    }

    private fun begin(ch: Channel, r: Streams.Resolved, g: Int) {
        val p = player ?: SharedPlayback.get(a).also { player = it }
        p.setVideoTextureView(tv)
        SharedPlayback.applyUserAudioState(p)
        p.trackSelectionParameters = p.trackSelectionParameters.buildUpon().setMaxVideoSize(maxWidth, maxHeight).build()
        if (previewListener == null) {
            previewListener = object : Player.Listener {
                override fun onRenderedFirstFrame() { RemoteLog.d("preview ok: ${current?.name}"); if (live == gen) view.animate().alpha(1f).setDuration(200).start() }
                override fun onVideoSizeChanged(v: VideoSize) { if (v.height > 0) view.setAspectRatio(v.width * v.pixelWidthHeightRatio / v.height) }
                override fun onPlayerError(e: PlaybackException) { RemoteLog.d("preview error ${e.errorCodeName} ${(e.cause as? androidx.media3.datasource.HttpDataSource.InvalidResponseCodeException)?.responseCode ?: ""}: ${current?.name} (${current?.id})"); if (releaseOnError) release() else stop() }
            }
            p.addListener(previewListener!!)
        }
        current = ch; live = g; view.setAspectRatio(16f / 9f)
        try {
            p.setMediaSource(Streams.source(ch, r.play, r.cur?.srno ?: 0, forceL3 = true))
            p.prepare()
            p.playWhenReady = true
            SharedPlayback.publishPreview(ch, r)
        } catch (_: Exception) { if (releaseOnError) release() else stop() }
    }

    /** Hides the picture and halts playback but keeps the player for the next channel. */
    fun stop() {
        gen++
        wait?.let { ui.removeCallbacks(it) }; wait = null
        view.animate().cancel(); view.alpha = 0f
        if (SharedPlayback.handoffPending || SharedPlayback.fullscreenOwnsPlayer) return
        SharedPlayback.clearPreview()
        player?.run { clearVideoTextureView(tv); stop(); clearMediaItems() }
    }

    /** Keeps the active preview alive while PlayerActivity takes ownership of the same ExoPlayer. */
    fun handoff(ch: Channel) {
        val p = player ?: return
        if (!SharedPlayback.markHandoff(ch.id)) return
        gen++
        wait?.let { ui.removeCallbacks(it) }; wait = null
        view.animate().cancel(); view.alpha = 0f
        p.clearVideoTextureView(tv)
    }

    fun release() {
        if (SharedPlayback.handoffPending || SharedPlayback.fullscreenOwnsPlayer) { player?.clearVideoTextureView(tv); return }
        stop()
    }

    fun close() {
        release()
        previewListener?.let { player?.removeListener(it) }
        previewListener = null
        pool.shutdownNow()
    }

    private companion object { const val DWELL_MS = 800L }
}
