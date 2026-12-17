package com.vistaar.tv

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Movie
import android.graphics.drawable.GradientDrawable
import android.os.SystemClock
import android.view.Gravity
import android.view.View
import android.view.animation.AccelerateInterpolator
import android.view.animation.DecelerateInterpolator
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView

/** Non-interactive mobile buffering layer; the GIF is decoded only while it is visible. */
internal class SignalBufferingOverlay(context: Context) : FrameLayout(context) {
    private fun dp(n: Int) = (n * resources.displayMetrics.density).toInt()
    private val picture = GifView(context)
    private val content = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        gravity = Gravity.CENTER
        background = GradientDrawable().apply {
            setColor(0x44191C24); cornerRadius = dp(24).toFloat()
            setStroke(dp(1), 0x33FFFFFF)
        }
        addView(picture, LinearLayout.LayoutParams(-1, 0, 1f))
        addView(LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER
            setPadding(dp(8), dp(3), dp(8), dp(3))
            background = GradientDrawable().apply { setColor(0xCC14171D.toInt()); cornerRadius = dp(20).toFloat() }
            addView(label("Signal kheench ke laa rahe hain... Bas thoda aur!", 11f, Color.WHITE))
            addView(label("Tugging the LIVE signal back... Loading...", 9f, 0xFFBFC3CA.toInt()))
        }, LinearLayout.LayoutParams(-2, -2).apply { gravity = Gravity.CENTER_HORIZONTAL; bottomMargin = dp(3) })
    }

    private fun label(value: String, size: Float, color: Int) = TextView(context).apply {
        text = value; textSize = size; setTextColor(color); gravity = Gravity.CENTER
        maxLines = 1; includeFontPadding = false
    }

    init {
        visibility = View.GONE
        isClickable = false; isFocusable = false
        setBackgroundColor(0x66000000)
        addView(content, LayoutParams(dp(250), dp(140), Gravity.CENTER))
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        // Leave the header and the bottom control row clear in both orientations.
        val availableHeight = (h - dp(104)).coerceAtLeast(dp(50))
        val width = minOf((w * .90f).toInt(), dp(520))
        val height = minOf(availableHeight, (width * .56f).toInt() + dp(38))
        content.layoutParams = LayoutParams(width, height, Gravity.CENTER)
    }

    fun show() {
        animate().cancel(); content.animate().cancel()
        if (visibility == View.VISIBLE && alpha == 1f) return
        picture.start()
        visibility = View.VISIBLE; alpha = 0f
        content.scaleX = .92f; content.scaleY = .92f
        animate().alpha(1f).setDuration(300).setInterpolator(DecelerateInterpolator()).start()
        content.animate().scaleX(1f).scaleY(1f).setDuration(300).setInterpolator(DecelerateInterpolator()).start()
    }

    fun hide(immediate: Boolean = false) {
        animate().cancel(); content.animate().cancel()
        if (visibility != View.VISIBLE || immediate) {
            visibility = View.GONE; picture.stop(); return
        }
        content.animate().scaleX(.95f).scaleY(.95f).setDuration(250).setInterpolator(AccelerateInterpolator()).start()
        animate().alpha(0f).setDuration(250).setInterpolator(AccelerateInterpolator()).withEndAction {
            visibility = View.GONE; picture.stop()
        }.start()
    }

    private class GifView(context: Context) : View(context) {
        init { setLayerType(View.LAYER_TYPE_SOFTWARE, null) }
        private var movie: Movie? = null
        private var started = 0L
        fun start() {
            if (movie == null) movie = resources.openRawResource(R.raw.signal_tug).use { Movie.decodeStream(it) }
            started = SystemClock.uptimeMillis(); invalidate()
        }
        fun stop() { movie = null; removeCallbacks(redraw) }
        private val redraw = Runnable { invalidate() }
        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            val animation = movie ?: return
            val duration = animation.duration().takeIf { it > 0 } ?: 4000
            animation.setTime(((SystemClock.uptimeMillis() - started) % duration).toInt())
            val scale = minOf(width.toFloat() / animation.width(), height.toFloat() / animation.height())
            canvas.save()
            canvas.translate((width - animation.width() * scale) / 2f, (height - animation.height() * scale) / 2f)
            canvas.scale(scale, scale); animation.draw(canvas, 0f, 0f); canvas.restore()
            postDelayed(redraw, 42)
        }
    }
}
