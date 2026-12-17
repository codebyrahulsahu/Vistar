package com.vistaar.tv

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Paint
import android.os.SystemClock
import android.view.View
import android.view.animation.LinearInterpolator
import java.io.ByteArrayOutputStream

/** A non-interactive overlay drawn entirely within the mobile video viewport. */
internal class SignalBufferingOverlay(context: Context) : View(context) {
    private enum class State { IDLE, ENTERING, TEASING, PLAY_DEAD_KO }
    private var state = State.IDLE
    private var currentOffsetX = 0f
    private var showWhenSized = false
    private var movement: ValueAnimator? = null
    private var walk: LocalWebp? = null
    private var tease: LocalWebp? = null
    private var ko: LocalWebp? = null
    private var phaseStarted = 0L
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val redraw = Runnable { invalidate() }

    // INVISIBLE still participates in layout; a GONE view has no viewport dimensions.
    init { visibility = INVISIBLE; isClickable = false; isFocusable = false }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        if (showWhenSized && w > 0 && h > 0) show()
    }

    fun show() {
        hide(true)
        if (width <= 0 || height <= 0) { showWhenSized = true; return }
        walk = LocalWebp(context, R.raw.gremlin_walk)
        state = State.ENTERING
        visibility = VISIBLE
        phaseStarted = SystemClock.uptimeMillis()
        currentOffsetX = width * .55f
        movement = ValueAnimator.ofFloat(currentOffsetX, 0f).apply {
            duration = 3000
            interpolator = LinearInterpolator()
            addUpdateListener { currentOffsetX = it.animatedValue as Float; invalidate() }
            addListener(object : AnimatorListenerAdapter() {
                override fun onAnimationEnd(animation: Animator) {
                    if (state != State.ENTERING) return
                    currentOffsetX = 0f
                    tease = LocalWebp(context, R.raw.gremlin_tease)
                    phaseStarted = SystemClock.uptimeMillis()
                    state = State.TEASING
                    invalidate()
                }
            })
            start()
        }
        invalidate()
    }

    /** Only a successful resume triggers KO; all other exits clear immediately. */
    fun hide(immediate: Boolean = false) {
        if (!immediate && state == State.PLAY_DEAD_KO) return
        if (!immediate && (state == State.ENTERING || state == State.TEASING)) {
            // Change state before cancel: ValueAnimator invokes onAnimationEnd on cancel.
            state = State.PLAY_DEAD_KO
            movement?.cancel(); movement = null
            walk?.release(); walk = null
            tease?.release(); tease = null
            ko = LocalWebp(context, R.raw.gremlin_ko)
            phaseStarted = SystemClock.uptimeMillis()
            invalidate()
            return
        }
        showWhenSized = false
        state = State.IDLE
        movement?.cancel(); movement = null
        removeCallbacks(redraw)
        walk?.release(); walk = null
        tease?.release(); tease = null
        ko?.release(); ko = null
        visibility = INVISIBLE
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val elapsed = SystemClock.uptimeMillis() - phaseStarted
        when (state) {
            State.ENTERING -> drawFrame(canvas, walk, elapsed, 255, true)
            State.TEASING -> {
                if (elapsed < 200) drawFrame(canvas, walk, elapsed, (255 * (200 - elapsed) / 200).toInt(), true)
                else if (walk != null) { walk?.release(); walk = null }
                drawFrame(canvas, tease, elapsed, (255 * elapsed / 200).toInt().coerceAtMost(255), true)
            }
            State.PLAY_DEAD_KO -> {
                if (elapsed >= 800) { hide(true); return }
                val alpha = if (elapsed < 550) 255 else (255 * (800 - elapsed) / 250).toInt()
                drawFrame(canvas, ko, elapsed, alpha, false)
            }
            State.IDLE -> return
        }
        removeCallbacks(redraw)
        postDelayed(redraw, 33)
    }

    private fun drawFrame(canvas: Canvas, asset: LocalWebp?, elapsed: Long, alpha: Int, loop: Boolean) {
        val bitmap = asset?.frame(elapsed, loop) ?: return
        // The source has transparent padding: the visible character occupies about 70% of its height.
        val portrait = resources.configuration.orientation == android.content.res.Configuration.ORIENTATION_PORTRAIT
        val targetHeight = height * if (portrait) .42f else .54f
        val scale = targetHeight / bitmap.height
        val left = width / 2f + currentOffsetX - bitmap.width * scale / 2f
        val top = (height - targetHeight) / 2f
        paint.alpha = alpha.coerceIn(0, 255)
        canvas.save(); canvas.translate(left, top); canvas.scale(scale, scale)
        canvas.drawBitmap(bitmap, 0f, 0f, paint); canvas.restore()
    }

    /** Decodes our independent full-frame WebPs on all supported Android versions (including API 23–27). */
    private class LocalWebp(context: Context, resource: Int) {
        private data class Frame(val bytes: ByteArray, val duration: Int, var bitmap: Bitmap? = null)
        private val frames = mutableListOf<Frame>()
        private var totalDuration = 0

        init {
            val bytes = context.resources.openRawResource(resource).use { it.readBytes() }
            fun intAt(i: Int) = (bytes[i].toInt() and 255) or ((bytes[i + 1].toInt() and 255) shl 8) or
                ((bytes[i + 2].toInt() and 255) shl 16) or ((bytes[i + 3].toInt() and 255) shl 24)
            var pos = 12
            while (pos + 8 <= bytes.size) {
                val size = intAt(pos + 4)
                if (size < 0 || pos + 8L + size > bytes.size) break
                if (bytes[pos] == 'A'.code.toByte() && bytes[pos + 1] == 'N'.code.toByte() &&
                    bytes[pos + 2] == 'M'.code.toByte() && bytes[pos + 3] == 'F'.code.toByte() && size >= 16) {
                    val payload = pos + 8
                    val duration = (bytes[payload + 12].toInt() and 255) or ((bytes[payload + 13].toInt() and 255) shl 8) or ((bytes[payload + 14].toInt() and 255) shl 16)
                    val image = bytes.copyOfRange(payload + 16, payload + size)
                    val out = ByteArrayOutputStream()
                    out.write(byteArrayOf(82, 73, 70, 70)) // RIFF
                    val len = image.size + 4
                    out.write(byteArrayOf(len.toByte(), (len shr 8).toByte(), (len shr 16).toByte(), (len shr 24).toByte()))
                    out.write(byteArrayOf(87, 69, 66, 80)); out.write(image) // WEBP + VP8L
                    val d = duration.coerceAtLeast(1)
                    frames.add(Frame(out.toByteArray(), d)); totalDuration += d
                }
                pos += 8 + size + (size and 1)
            }
        }

        fun frame(elapsed: Long, loop: Boolean): Bitmap? {
            if (frames.isEmpty()) return null
            var time = if (loop) elapsed % totalDuration else elapsed.coerceAtMost((totalDuration - 1).toLong())
            val selected = frames.firstOrNull { f -> if (time < f.duration) true else { time -= f.duration; false } } ?: frames.last()
            return selected.bitmap ?: BitmapFactory.decodeByteArray(selected.bytes, 0, selected.bytes.size)?.also { selected.bitmap = it }
        }
        fun release() { frames.forEach { it.bitmap?.recycle(); it.bitmap = null }; frames.clear() }
    }
}
