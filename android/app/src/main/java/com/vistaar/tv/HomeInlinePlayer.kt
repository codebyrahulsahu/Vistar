package com.vistaar.tv

import android.app.Activity
import android.graphics.Color
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.SeekBar

/** Home's live picture; stream and labels always come from the currently selected channel. */
internal class HomeInlinePlayer(private val activity: Activity, private val fullscreen: () -> Unit,
    private val previous: () -> Unit, private val next: () -> Unit, private val numberSelect: (Channel) -> Unit,
    private val preview: PreviewPlayer = PreviewPlayer(activity, releaseOnError = true, previewBeforePlay = true)) {
    private fun dp(n: Int) = activity.mobileDp(n)
    private val fallback = LogoBox(activity, 96, 12, N.SURFACE)
    private val watermark = LogoBox(activity, 56, 8, N.SURFACE)
    private val channelName = activity.mobileText("", 13, Color.WHITE, true).apply { maxLines = 1 }
    private var muted = true
    private var channel: Channel? = null
    private var seeking = false
    private val progress = SeekBar(activity).apply {
        max = 1000; contentDescription = "Seek live stream"; isEnabled = false
        setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onStartTrackingTouch(bar: SeekBar) { seeking = true; preview.setMenuOpen(true) }
            override fun onProgressChanged(bar: SeekBar, value: Int, fromUser: Boolean) = Unit
            override fun onStopTrackingTouch(bar: SeekBar) {
                preview.seekDuration()?.let { duration -> previewSeekTarget(bar.progress, duration, bar.max)?.let(preview::seekTo) }
                seeking = false; preview.setMenuOpen(false)
            }
        })
        val bar = this
        val tick = object : Runnable {
            override fun run() {
                val duration = preview.seekDuration()
                bar.isEnabled = duration != null
                if (!seeking) bar.progress = if (duration == null) 0 else previewSeekProgress(preview.seekPosition(), duration, bar.max)
                bar.postDelayed(this, 1000)
            }
        }
        addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(v: View) { removeCallbacks(tick); post(tick) }
            override fun onViewDetachedFromWindow(v: View) { removeCallbacks(tick) }
        })
    }
    private var expansion = 0f
    val view: View = object : FrameLayout(activity) {
        override fun onMeasure(w: Int, h: Int) {
            val width = View.MeasureSpec.getSize(w)
            super.onMeasure(w, View.MeasureSpec.makeMeasureSpec(width * 9 / 16 + (minOf(dp(32), width / 12) * expansion).toInt(), View.MeasureSpec.EXACTLY))
        }
    }.apply {
        background = rr(N.SURFACE2, dp(12), N.HAIR, dp(1)); clipRound(dp(12)); isFocusable = true
        contentDescription = "Inline channel player"
        addView(fallback, FrameLayout.LayoutParams(dp(72), dp(72), Gravity.CENTER))
        addView(preview.view, FrameLayout.LayoutParams(-1, -1))
        val live = previewLiveBadge(activity, preview)
        addView(live, FrameLayout.LayoutParams(-2, -2, Gravity.TOP or Gravity.START).apply { setMargins(dp(8), dp(8), 0, 0) })
        fun icon(res: Int, description: String, action: (View) -> Unit) = ImageView(context).apply {
            setImageResource(res); setColorFilter(Color.WHITE); contentDescription = description; isFocusable = true
            setPadding(dp(8), dp(8), dp(8), dp(8)); background = rr(0x9916191F.toInt(), dp(10))
            setOnClickListener { action(it) }
        }
        val topMenu = icon(R.drawable.ic_more_vertical, "Video quality and stream captions") { showInlinePlayerMenu(activity, it, preview) }
        val topControls = LinearLayout(context).apply {
            gravity = Gravity.CENTER_VERTICAL
            addView(watermark, LinearLayout.LayoutParams(dp(32), dp(32)))
            addView(topMenu, LinearLayout.LayoutParams(dp(40), dp(40)).apply { marginStart = dp(4) })
        }
        addView(topControls, FrameLayout.LayoutParams(-2, -2, Gravity.TOP or Gravity.END).apply { setMargins(0, dp(6), dp(6), 0) })
        val sound = icon(R.drawable.ic_preview_muted, "Unmute") { v ->
            muted = !muted; preview.setMuted(muted)
            (v as ImageView).setImageResource(if (muted) R.drawable.ic_preview_muted else R.drawable.ic_audio)
            v.contentDescription = if (muted) "Unmute" else "Mute"
        }
        val transport = inlinePreviewTransport(activity, preview, previous, next)
        addView(transport, FrameLayout.LayoutParams(-2, -2, Gravity.CENTER))
        addView(previewHdHint(activity, preview), FrameLayout.LayoutParams(-2, -2, Gravity.TOP or Gravity.START).apply { setMargins(dp(8), dp(34), 0, 0) })
        val lock = icon(R.drawable.ic_lock, "Lock player controls") { v ->
            val locked = !preview.isControlsLocked()
            v.contentDescription = if (locked) "Unlock player controls" else "Lock player controls"
            preview.setControlsLocked(locked)
        }.apply { tag = "inline-lock" }
        preview.onTransportChanged { lock.contentDescription = if (preview.isControlsLocked()) "Unlock player controls" else "Lock player controls" }
        val bottomControls = LinearLayout(context).apply {
            gravity = Gravity.CENTER_VERTICAL; setPadding(dp(2), 0, dp(2), 0)
            addView(channelName, LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = dp(3) })
            addView(icon(R.drawable.ic_aspect, "Fit or zoom") { v ->
                v.contentDescription = if (preview.toggleFit()) "Zoom video" else "Fit video"
            }, LinearLayout.LayoutParams(dp(36), dp(38)))
            addView(inlineChannelPad(activity, preview, numberSelect), LinearLayout.LayoutParams(dp(36), dp(38)))
            addView(icon(R.drawable.ic_captions, "Stream captions") { showInlineCaptionsMenu(activity, it, preview) }, LinearLayout.LayoutParams(dp(36), dp(38)))
            addView(sound, LinearLayout.LayoutParams(dp(36), dp(38)))
            addView(icon(R.drawable.ic_fullscreen, "Full screen") { fullscreen() }, LinearLayout.LayoutParams(dp(36), dp(38)))
        }
        addView(bottomControls, FrameLayout.LayoutParams(-1, dp(44), Gravity.BOTTOM).apply { bottomMargin = dp(4); marginStart = dp(44) })
        addView(lock, FrameLayout.LayoutParams(dp(38), dp(38), Gravity.BOTTOM or Gravity.START).apply { setMargins(dp(4), 0, 0, dp(7)) })
        addView(progress, FrameLayout.LayoutParams(-1, dp(26), Gravity.BOTTOM).apply { bottomMargin = dp(42); setMargins(dp(3), 0, dp(3), dp(42)) })
        val goLive = activity.mobileText("GO LIVE", 11, Color.WHITE, true).apply {
            gravity = Gravity.CENTER; contentDescription = "Jump to live"
            setPadding(dp(10), dp(3), dp(10), dp(3)); background = rr(0xD9000000.toInt(), dp(8))
            setOnClickListener { preview.goLive() }
        }
        addView(goLive, FrameLayout.LayoutParams(-2, dp(28), Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL).apply { bottomMargin = dp(70) })
        previewAutoHide(this, preview, transport, topControls, bottomControls, live, progress, lock, goLive)
        val countdown = LoadCountdown(activity, onNext = { next() }, onRetry = { channel?.let { preview.show(it, immediate = true) } })
        addView(countdown, FrameLayout.LayoutParams(-2, -2, Gravity.CENTER_VERTICAL or Gravity.END).apply { marginEnd = dp(6) })
        preview.onLoadChanged { loading -> if (loading) countdown.start() else countdown.cancel() }
    }.also { frame -> bindPreviewExpansion(frame, preview) { expansion = it; frame.requestLayout() } }
    fun bind(ch: Channel, start: Boolean) {
        channel = ch; fallback.visibility = View.VISIBLE; watermark.visibility = View.VISIBLE
        fallback.bind(ch); watermark.bind(ch)
        channelName.text = Catalog.label(ch)
        if (start) preview.show(ch, immediate = true)
    }
    fun clear() { channel = null; channelName.text = ""; fallback.visibility = View.INVISIBLE; watermark.visibility = View.INVISIBLE }
    fun resetToPreview() = preview.release()
    fun isPlaying() = preview.isPlaying()
    fun resume() { channel?.let { preview.show(it, immediate = true) } }
    fun pause() = preview.release()
    fun close() = preview.close()
}
