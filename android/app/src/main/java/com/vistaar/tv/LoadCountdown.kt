package com.vistaar.tv

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import kotlin.math.ceil

/** One cancellable first-frame timeout. The owner stops it when its player or view stops. */
internal class LoadCountdown(context: Context, private val onNext: () -> Unit, private val onRetry: () -> Unit) : FrameLayout(context) {
    private val handler = Handler(Looper.getMainLooper())
    private fun dp(n: Int) = context.mobileDp(n)
    private val ring = object : View(context) {
        var fraction = 1f
        var seconds = 10
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeWidth = dp(4).toFloat(); style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND }
        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            val inset = dp(4).toFloat(); val bounds = RectF(inset, inset, width - inset, height - inset)
            paint.color = 0x66FFFFFF; canvas.drawOval(bounds, paint)
            paint.color = Color.WHITE; canvas.drawArc(bounds, -90f, 360f * fraction, false, paint)
            paint.style = Paint.Style.FILL; paint.textSize = dp(18).toFloat(); paint.textAlign = Paint.Align.CENTER
            canvas.drawText("${seconds}s", width / 2f, height / 2f - (paint.ascent() + paint.descent()) / 2, paint)
            paint.style = Paint.Style.STROKE
        }
    }
    private var started = 0L
    private var active = false
    private val tick = object : Runnable {
        override fun run() {
            if (!active) return
            val elapsed = SystemClock.elapsedRealtime() - started
            val left = loadCountdownRemaining(elapsed)
            if (left == null) { handler.postDelayed(this, (1500L - elapsed).coerceAtLeast(1L)); return }
            if (left == 0L) { cancel(); onNext(); return }
            visibility = VISIBLE
            ring.fraction = left / 10_000f; ring.seconds = ceil(left / 1000.0).toInt(); ring.invalidate()
            handler.postDelayed(this, 32L)
        }
    }
    init {
        visibility = GONE
        background = rr(0xDF16191F.toInt(), dp(12), 0x55FFFFFF, dp(1))
        setPadding(dp(5), dp(5), dp(5), dp(5)); isClickable = true
        addView(LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER
            addView(ring, LinearLayout.LayoutParams(dp(58), dp(58)))
            addView(LinearLayout(context).apply {
                gravity = Gravity.CENTER
                fun button(text: String, action: () -> Unit) = context.mobileText(text, 11, Color.WHITE, true).apply {
                    gravity = Gravity.CENTER; contentDescription = "$text channel load countdown"; isFocusable = true
                    setPadding(dp(5), dp(6), dp(5), dp(6)); setOnClickListener { action() }
                }
                addView(button("Cancel") { cancel() })
                addView(button("Retry") { cancel(); onRetry() })
                addView(button("Next") { cancel(); onNext() })
            })
        }, LayoutParams(-2, -2, Gravity.CENTER))
    }
    fun start() { cancel(); active = true; started = SystemClock.elapsedRealtime(); handler.postDelayed(tick, 1500L) }
    fun cancel() { active = false; handler.removeCallbacks(tick); visibility = GONE }
    fun isActive() = active
    override fun onDetachedFromWindow() { cancel(); super.onDetachedFromWindow() }
}
