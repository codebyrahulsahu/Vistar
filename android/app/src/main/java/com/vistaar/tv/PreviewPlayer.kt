package com.vistaar.tv

import android.app.Activity
import android.os.Handler
import android.os.Looper
import android.view.TextureView
import android.view.View
import android.view.ViewGroup
import android.view.Gravity
import android.view.GestureDetector
import android.view.MotionEvent
import android.widget.FrameLayout
import android.graphics.Color
import android.widget.ImageView
import android.widget.LinearLayout
import androidx.recyclerview.widget.RecyclerView
import androidx.media3.common.C
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.VideoSize
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.SubtitleView
import androidx.media3.common.text.CueGroup
import java.util.concurrent.Executors

/**
 * Muted, low-resolution live picture for the preview panel. Starts after the focus has rested on a channel for a moment,
 * stays invisible until the first frame, and falls back to the artwork on any error. Release it in onPause: many TVs have one decoder.
 */
class PreviewPlayer(private val a: Activity, private val maxWidth: Int = 854, private val maxHeight: Int = 480, private val releaseOnError: Boolean = false, private val previewBeforePlay: Boolean = false) {
    private val tv = TextureView(a)
    private val subtitles = SubtitleView(a).apply { setBottomPaddingFraction(.25f) }
    val view = AspectRatioFrameLayout(a).apply {
        resizeMode = AspectRatioFrameLayout.RESIZE_MODE_ZOOM; alpha = 0f
        addView(tv); addView(subtitles, android.widget.FrameLayout.LayoutParams(-1, -1))
    }
    private val ui = Handler(Looper.getMainLooper())
    private val pool = Executors.newSingleThreadExecutor()
    private var player: ExoPlayer? = null
    private var muted = true
    private var fullPlayback = false
    private var menuOpen = false
    private var controlsLocked = false
    fun isControlsLocked() = controlsLocked
    fun setControlsLocked(locked: Boolean) { controlsLocked = locked; notifyTransport(fullPlayback) }
    fun toggleFit(): Boolean {
        val fit = view.resizeMode != AspectRatioFrameLayout.RESIZE_MODE_FIT
        view.resizeMode = if (fit) AspectRatioFrameLayout.RESIZE_MODE_FIT else AspectRatioFrameLayout.RESIZE_MODE_ZOOM
        return fit
    }
    fun seekDuration(): Long? = player?.let { p -> p.duration.takeIf { p.isCurrentMediaItemSeekable && it > 0 && it != C.TIME_UNSET } }
    fun seekPosition(): Long = player?.currentPosition ?: 0L
    fun seekTo(position: Long) { seekDuration()?.let { player?.seekTo(position.coerceIn(0L, it)) } }
    fun controlsCanAutoHide() = fullPlayback && !menuOpen
    fun setMenuOpen(open: Boolean) { menuOpen = open; notifyTransport(fullPlayback) }
    private val transportListeners = mutableListOf<(Boolean) -> Unit>()
    private val loadListeners = mutableListOf<(Boolean) -> Unit>()
    fun onLoadChanged(listener: (Boolean) -> Unit) { loadListeners.add(listener) }
    private fun notifyLoad(loading: Boolean) { loadListeners.toList().forEach { it(loading) } }
    fun onTransportChanged(listener: (Boolean) -> Unit) { transportListeners.add(listener) }
    private fun notifyTransport(playing: Boolean) { transportListeners.toList().forEach { it(playing) } }
    fun setMuted(value: Boolean) { muted = value; player?.volume = if (muted || (previewBeforePlay && !fullPlayback)) 0f else 1f }
    fun isPlaying(): Boolean = player?.isPlaying == true
    fun behindLive(): Long? {
        val p = player ?: return null
        if (!p.isCurrentMediaItemLive) return null
        return behindLiveWindow(p.duration, p.currentPosition, p.isCurrentMediaItemSeekable)
    }
    fun goLive() { player?.let { if (it.isCurrentMediaItemLive && it.isCurrentMediaItemSeekable) it.seekToDefaultPosition() } }
    fun seekRelative(delta: Long): Boolean {
        if (controlsLocked) return false
        val p = player ?: return false
        val target = seekTarget(p.currentPosition, p.duration, delta, p.isCurrentMediaItemSeekable) ?: return false
        p.seekTo(target); return true
    }
    fun setCaptionLanguage(language: String?) { StreamCaptions.select(player, language); if (language == null) subtitles.setCues(emptyList()) }
    fun qualityHeights(): List<Int> = player?.currentTracks?.groups.orEmpty()
        .filter { it.type == C.TRACK_TYPE_VIDEO }
        .flatMap { group -> (0 until group.length).filter { group.isTrackSupported(it) }.map { group.getTrackFormat(it).height } }
        .filter { it > 0 }.distinct().sortedDescending()
    fun setQualityHeight(height: Int?) {
        player?.let { p ->
            p.trackSelectionParameters = p.trackSelectionParameters.buildUpon()
                .clearOverridesOfType(C.TRACK_TYPE_VIDEO)
                .setMaxVideoSize(Int.MAX_VALUE, height ?: Int.MAX_VALUE).build()
        }
    }
    fun togglePlayback(): Boolean {
        if (previewBeforePlay) {
            // Changing adaptive track limits does not replace the source or reset the live position.
            // A selection made during resolution is applied when the player is constructed.
            if (requestedId == null) return false
            fullPlayback = !fullPlayback
            val (width, height) = previewVideoLimit(fullPlayback, maxWidth, maxHeight)
            player?.let { p ->
                p.trackSelectionParameters = p.trackSelectionParameters.buildUpon()
                    .clearOverridesOfType(C.TRACK_TYPE_VIDEO).setMaxVideoSize(width, height).build()
                p.volume = previewVolume(fullPlayback, muted)
            }
            notifyTransport(fullPlayback)
            return fullPlayback
        }
        val p = player ?: return false
        if (p.playWhenReady) p.pause() else p.play()
        return p.playWhenReady
    }
    @Volatile private var gen = 0
    private var wait: Runnable? = null
    private var retry: Runnable? = null
    private var retryCount = 0
    private var requestedId: Long? = null
    private var current: Channel? = null
    private var live = 0 // generation of the channel now loaded; the listener outlives single channels

    /** Shows [ch] after [DWELL_MS] unless another call comes first. */
    fun show(ch: Channel, immediate: Boolean = false) = showInternal(ch, immediate, false)
    private fun showInternal(ch: Channel, immediate: Boolean, retrying: Boolean) {
        if (requestedId != ch.id) { requestedId = ch.id; retryCount = 0 }
        stop(preserveLoad = retrying)
        if (!retrying) notifyLoad(true)
        val g = gen
        wait = Runnable {
            pool.execute {
                if (g != gen) return@execute
                val r = try { Streams.resolve(ch) } catch (_: Exception) {
                    if (releaseOnError) ui.post { scheduleRetry(ch, g) }
                    return@execute
                }
                a.runOnUiThread { if (g == gen && !a.isFinishing) begin(ch, r, g) }
            }
        }.also { ui.postDelayed(it, if (immediate) 0L else DWELL_MS) }
    }

    private fun begin(ch: Channel, r: Streams.Resolved, g: Int) {
        val p = player ?: ExoPlayer.Builder(a)
            .setLoadControl(DefaultLoadControl.Builder().setBufferDurationsMs(2_000, 8_000, 500, 1_000).build()).build().also { np ->
                player = np; np.volume = if (previewBeforePlay) previewVolume(fullPlayback, muted) else if (muted) 0f else 1f; np.setVideoTextureView(tv)
                val (width, height) = previewVideoLimit(previewBeforePlay && fullPlayback, maxWidth, maxHeight)
                np.trackSelectionParameters = np.trackSelectionParameters.buildUpon().setMaxVideoSize(width, height).build()
                StreamCaptions.apply(np)
                np.addListener(object : Player.Listener {
                    override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) { notifyTransport(if (previewBeforePlay) fullPlayback else playWhenReady) }
                    override fun onRenderedFirstFrame() { RemoteLog.d("preview ok: ${current?.name}"); if (live == gen) { retryCount = 0; notifyLoad(false); view.animate().alpha(1f).setDuration(200).start() } }
                    override fun onCues(cueGroup: CueGroup) { subtitles.setCues(cueGroup.cues) }
                    override fun onVideoSizeChanged(v: VideoSize) { if (v.height > 0) view.setAspectRatio(v.width * v.pixelWidthHeightRatio / v.height) }
                    override fun onPlayerError(e: PlaybackException) {
                        RemoteLog.d("preview error ${e.errorCodeName}: ${current?.name} (${current?.id})")
                        val ch = current; val generation = live
                        if (releaseOnError && ch != null && generation == gen) {
                            view.animate().cancel(); view.alpha = 0f
                            player?.release(); player = null
                            scheduleRetry(ch, generation)
                        } else stop(preserveLoad = true)
                    }
                })
            }
        current = ch; live = g; view.setAspectRatio(16f / 9f)
        try {
            p.setMediaSource(Streams.source(ch, r.play, r.cur?.srno ?: 0, forceL3 = true)); p.prepare(); p.playWhenReady = true
        } catch (_: Exception) {
            if (releaseOnError) { player?.release(); player = null; scheduleRetry(ch, g) } else stop(preserveLoad = true)
        }
    }

    private fun scheduleRetry(ch: Channel, generation: Int) {
        if (generation != gen || a.isFinishing || a.isDestroyed) return
        retry?.let { ui.removeCallbacks(it) }
        val delay = previewRetryDelayMillis(retryCount)
        retryCount = (retryCount + 1).coerceAtMost(5)
        retry = Runnable { if (generation == gen && !a.isFinishing && !a.isDestroyed) showInternal(ch, immediate = true, retrying = true) }
        ui.postDelayed(retry!!, delay)
    }

    /** Hides the picture and halts playback but keeps the player for the next channel. */
    fun stop(preserveLoad: Boolean = false) {
        if (!preserveLoad) notifyLoad(false)
        gen++
        wait?.let { ui.removeCallbacks(it) }; wait = null
        retry?.let { ui.removeCallbacks(it) }; retry = null
        view.animate().cancel(); view.alpha = 0f; subtitles.setCues(emptyList())
        player?.run { stop(); clearMediaItems() }
    }

    fun release() { stop(); player?.release(); player = null; requestedId = null; retryCount = 0; fullPlayback = false; controlsLocked = false; notifyTransport(false) }

    fun close() { release(); transportListeners.clear(); loadListeners.clear(); pool.shutdownNow() }

    private companion object { const val DWELL_MS = 800L }
}

/** The last channel selected in a browser or player, used when opening its schedule from Search. */
internal object SelectedChannel { var id: Long? = null }

/** Controls stay unobtrusive over the picture and reappear when the preview is tapped. */
internal fun previewAutoHide(container: ViewGroup, player: PreviewPlayer, vararg controls: View) {
    val hide = Runnable {
        if (player.controlsCanAutoHide()) controls.filterNot { player.isControlsLocked() && it.tag == "inline-lock" }.forEach { it.animate().alpha(0f).setDuration(200).withEndAction { it.visibility = View.INVISIBLE }.start() }
    }
    fun show() {
        container.removeCallbacks(hide)
        controls.forEach {
            it.animate().cancel()
            it.visibility = if (player.isControlsLocked() && it.tag != "inline-lock") View.INVISIBLE else View.VISIBLE
            it.alpha = 1f
        }
        if (player.controlsCanAutoHide()) container.postDelayed(hide, 1_500)
    }
    player.onTransportChanged { show() }
    container.setOnClickListener { show() }
    val indicator = (container as? FrameLayout)?.let { frame ->
        android.widget.TextView(container.context).apply {
            gravity = Gravity.CENTER; setTextColor(Color.WHITE); textSize = 14f; visibility = View.GONE
            val pad = container.context.mobileDp(10); setPadding(pad, pad, pad, pad)
            background = rr(0xCC16191F.toInt(), container.context.mobileDp(22))
            frame.addView(this, FrameLayout.LayoutParams(-2, -2, Gravity.CENTER))
        }
    }
    var firstX = 0f
    val detector = GestureDetector(container.context, object : GestureDetector.SimpleOnGestureListener() {
        override fun onDown(e: MotionEvent): Boolean { show(); return true }
        override fun onDoubleTap(e: MotionEvent): Boolean { firstX = e.x; return true }
        override fun onDoubleTapEvent(e: MotionEvent): Boolean {
            if (e.actionMasked == MotionEvent.ACTION_UP) {
                videoDoubleTapSeekDelta(firstX, e.x, container.width)?.let { delta ->
                    if (player.seekRelative(delta)) indicator?.let { label ->
                        val lp = label.layoutParams as FrameLayout.LayoutParams
                        lp.gravity = Gravity.CENTER_VERTICAL or (if (delta < 0) Gravity.START else Gravity.END)
                        lp.setMargins(container.context.mobileDp(12), 0, container.context.mobileDp(12), 0); label.layoutParams = lp
                        label.text = if (delta < 0) "−10s" else "+10s"
                        label.animate().cancel(); label.alpha = 1f; label.visibility = View.VISIBLE
                        label.animate().setStartDelay(250).alpha(0f).setDuration(350).withEndAction { label.visibility = View.GONE }.start()
                    }
                }
            }
            return true
        }
    })
    container.setOnTouchListener { _, event -> detector.onTouchEvent(event); true }
    fun resetOnTouch(control: View) {
        control.setOnTouchListener { _, event -> if (event.actionMasked == android.view.MotionEvent.ACTION_DOWN) show(); false }
        if (control is ViewGroup) for (index in 0 until control.childCount) resetOnTouch(control.getChildAt(index))
    }
    controls.forEach { control ->
        resetOnTouch(control)
        control.addOnLayoutChangeListener(object : View.OnLayoutChangeListener {
            override fun onLayoutChange(v: View, l: Int, t: Int, r: Int, b: Int, ol: Int, ot: Int, or: Int, ob: Int) {
                v.removeOnLayoutChangeListener(this); show()
            }
        })
    }
    container.addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
        override fun onViewAttachedToWindow(v: View) = Unit
        override fun onViewDetachedFromWindow(v: View) { container.removeCallbacks(hide); controls.forEach { it.animate().cancel() } }
    })
}

/** Scroll first, then focus the newly attached row rather than focusing before it exists. */
internal fun RecyclerView.smoothScrollAndFocus(position: Int) {
    if (position < 0) return
    val listener = object : RecyclerView.OnScrollListener() {
        override fun onScrollStateChanged(recyclerView: RecyclerView, newState: Int) {
            if (newState == RecyclerView.SCROLL_STATE_IDLE) {
                recyclerView.removeOnScrollListener(this)
                recyclerView.findViewHolderForAdapterPosition(position)?.itemView?.requestFocus()
            }
        }
    }
    addOnScrollListener(listener)
    smoothScrollToPosition(position)
    post {
        if (scrollState == RecyclerView.SCROLL_STATE_IDLE) {
            removeOnScrollListener(listener)
            findViewHolderForAdapterPosition(position)?.itemView?.requestFocus()
        }
    }
}

/** Lightweight transport for the tab-owned live player; channel actions remain scoped to its list. */
internal fun inlinePreviewTransport(activity: Activity, player: PreviewPlayer, previous: () -> Unit, next: () -> Unit): View = LinearLayout(activity).apply {
    gravity = Gravity.CENTER
    fun control(icon: Int, description: String, action: () -> Unit) = ImageView(context).apply {
        setImageResource(icon); setColorFilter(Color.WHITE); contentDescription = description; isFocusable = true
        val inset = activity.mobileDp(11); setPadding(inset, inset, inset, inset)
        background = rr(0x7716191F, activity.mobileDp(22)); setOnClickListener { action() }
    }
    addView(control(R.drawable.ic_channel_previous, "Previous channel", previous), LinearLayout.LayoutParams(activity.mobileDp(44), activity.mobileDp(44)))
    val play = ImageView(context).apply {
        setImageResource(R.drawable.ic_play); setColorFilter(Color.WHITE); contentDescription = "Play"; isFocusable = true
        val inset = activity.mobileDp(10); setPadding(inset, inset, inset, inset)
        background = rr(0x7716191F, activity.mobileDp(24))
        setOnClickListener {
            val playing = player.togglePlayback()
            setImageResource(if (playing) R.drawable.ic_pause else R.drawable.ic_play)
            contentDescription = if (playing) "Pause" else "Play"
        }
    }
    player.onTransportChanged { playing ->
        play.setImageResource(if (playing) R.drawable.ic_pause else R.drawable.ic_play)
        play.contentDescription = if (playing) "Pause" else "Play"
    }
    addView(play, LinearLayout.LayoutParams(activity.mobileDp(48), activity.mobileDp(48)).apply { marginStart = activity.mobileDp(12); marginEnd = activity.mobileDp(12) })
    addView(control(R.drawable.ic_channel_next, "Next channel", next), LinearLayout.LayoutParams(activity.mobileDp(44), activity.mobileDp(44)))
}

/** Discrete status outside the transport controls, visible only during low-quality preview. */
internal fun previewHdHint(activity: Activity, player: PreviewPlayer): View = activity.mobileText("Tap Play for HD", 10, Color.WHITE, true).apply {
    setPadding(activity.mobileDp(6), activity.mobileDp(3), activity.mobileDp(6), activity.mobileDp(3))
    background = rr(0xB016191F.toInt(), activity.mobileDp(6))
    player.onTransportChanged { playing -> visibility = if (playing) View.GONE else View.VISIBLE }
}

/** A live-edge action; missing or non-seekable timelines never fabricate an offset. */
internal fun previewLiveBadge(activity: Activity, player: PreviewPlayer): View = activity.mobileText("● LIVE", 10, Color.WHITE, true).apply {
    gravity = Gravity.CENTER; setPadding(activity.mobileDp(6), activity.mobileDp(3), activity.mobileDp(6), activity.mobileDp(3))
    background = rr(N.LIVE, activity.mobileDp(4)); contentDescription = "Go live"
    setOnClickListener { player.goLive() }
    val tick = object : Runnable {
        override fun run() {
            val offset = player.behindLive()
            text = if (offset != null && offset >= 2_000L) "GO LIVE (−${offset / 1000}s)" else "● LIVE"
            postDelayed(this, 1_000)
        }
    }
    addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
        override fun onViewAttachedToWindow(v: View) { removeCallbacks(tick); post(tick) }
        override fun onViewDetachedFromWindow(v: View) { removeCallbacks(tick) }
    })
}
