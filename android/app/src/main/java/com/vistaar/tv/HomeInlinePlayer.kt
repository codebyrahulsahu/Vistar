package com.vistaar.tv

import android.app.Activity
import android.graphics.Color
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.PopupMenu
import android.widget.ProgressBar
import android.content.res.ColorStateList

/** Home's live picture; stream and labels always come from the currently selected channel. */
internal class HomeInlinePlayer(private val activity: Activity, private val fullscreen: () -> Unit,
    private val previous: () -> Unit, private val next: () -> Unit) {
    private fun dp(n: Int) = activity.mobileDp(n)
    private val preview = PreviewPlayer(activity, releaseOnError = true, previewBeforePlay = true)
    private val fallback = LogoBox(activity, 96, 12, N.SURFACE)
    private val watermark = LogoBox(activity, 56, 8, N.SURFACE)
    private val channelLogo = LogoBox(activity, 48, 8, N.SURFACE)
    private val channelName = activity.mobileText("", 13, Color.WHITE, true).apply { maxLines = 1 }
    private val qualityBadge = activity.mobileText("", 10, Color.WHITE, true).apply {
        gravity = Gravity.CENTER; background = rr(0xAA16191F.toInt(), dp(6)); contentDescription = "Video quality"
    }
    private var muted = true
    private var channel: Channel? = null
    private val progress = ProgressBar(activity, null, android.R.attr.progressBarStyleHorizontal).apply {
        max = 1000; this.progress = 1000; progressTintList = ColorStateList.valueOf(N.LIVE)
    }
    val view: View = object : FrameLayout(activity) {
        override fun onMeasure(w: Int, h: Int) {
            val width = View.MeasureSpec.getSize(w)
            super.onMeasure(w, View.MeasureSpec.makeMeasureSpec(width * 9 / 16, View.MeasureSpec.EXACTLY))
        }
    }.apply {
        background = rr(N.SURFACE2, dp(12), N.HAIR, dp(1)); clipRound(dp(12))
        addView(fallback, FrameLayout.LayoutParams(dp(72), dp(72), Gravity.CENTER))
        addView(preview.view, FrameLayout.LayoutParams(-1, -1))
        addView(activity.mobileText("● LIVE", 10, Color.WHITE, true).apply {
            gravity = Gravity.CENTER; setPadding(dp(6), dp(3), dp(6), dp(3)); background = rr(N.LIVE, dp(4))
        }, FrameLayout.LayoutParams(-2, -2, Gravity.TOP or Gravity.START).apply { setMargins(dp(8), dp(8), 0, 0) })
        fun icon(res: Int, description: String, action: (View) -> Unit) = ImageView(context).apply {
            setImageResource(res); setColorFilter(Color.WHITE); contentDescription = description
            setPadding(dp(8), dp(8), dp(8), dp(8)); background = rr(0x9916191F.toInt(), dp(10))
            setOnClickListener { action(it) }
        }
        val topMenu = icon(R.drawable.ic_more_vertical, "Video quality") { showQuality(it) }
        addView(LinearLayout(context).apply {
            gravity = Gravity.CENTER_VERTICAL
            addView(watermark, LinearLayout.LayoutParams(dp(32), dp(32)))
            addView(topMenu, LinearLayout.LayoutParams(dp(40), dp(40)).apply { marginStart = dp(4) })
        }, FrameLayout.LayoutParams(-2, -2, Gravity.TOP or Gravity.END).apply { setMargins(0, dp(6), dp(6), 0) })
        val sound = icon(R.drawable.ic_preview_muted, "Unmute") { v ->
            muted = !muted; preview.setMuted(muted)
            (v as ImageView).setImageResource(if (muted) R.drawable.ic_preview_muted else R.drawable.ic_audio)
            v.contentDescription = if (muted) "Unmute" else "Mute"
        }
        val transport = inlinePreviewTransport(activity, preview, previous, next)
        addView(transport, FrameLayout.LayoutParams(-2, -2, Gravity.CENTER))
        addView(previewHdHint(activity, preview), FrameLayout.LayoutParams(-2, -2, Gravity.TOP or Gravity.START).apply { setMargins(dp(8), dp(34), 0, 0) })
        previewAutoHide(this, transport)
        addView(LinearLayout(context).apply {
            gravity = Gravity.CENTER_VERTICAL; setPadding(dp(6), 0, dp(6), 0)
            addView(channelLogo, LinearLayout.LayoutParams(dp(32), dp(32)))
            addView(channelName, LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = dp(6) })
            addView(sound, LinearLayout.LayoutParams(dp(38), dp(38)))
            addView(icon(R.drawable.ic_fullscreen, "Full screen") { fullscreen() }, LinearLayout.LayoutParams(dp(38), dp(38)))
        }, FrameLayout.LayoutParams(-1, dp(44), Gravity.BOTTOM).apply { bottomMargin = dp(4) })
        addView(progress, FrameLayout.LayoutParams(-1, dp(3), Gravity.BOTTOM))
    }
    private fun showQuality(anchor: View) {
        val heights = preview.qualityHeights()
        PopupMenu(activity, anchor).apply {
            menu.add("Auto").setOnMenuItemClickListener { preview.setQualityHeight(null); qualityBadge.text = if (channel?.hd == true) "HD" else "Auto"; true }
            heights.forEach { height -> menu.add("${height}p").setOnMenuItemClickListener {
                preview.setQualityHeight(height); qualityBadge.text = if (height >= 720) "HD" else "${height}p"; true
            } }
            show()
        }
    }
    fun bind(ch: Channel, start: Boolean) {
        channel = ch; fallback.bind(ch); watermark.bind(ch); channelLogo.bind(ch)
        progress.progress = progress.max
        channelName.text = Catalog.label(ch); qualityBadge.text = if (ch.hd) "HD" else "Auto"
        if (start) preview.show(ch, immediate = true)
    }
    fun setProgress(fraction: Float) { progress.progress = (fraction.coerceIn(0f, 1f) * 1000).toInt() }
    fun isPlaying() = preview.isPlaying()
    fun resume() { channel?.let { preview.show(it, immediate = true) } }
    fun pause() = preview.release()
    fun close() = preview.close()
}
