package com.vistaar.tv

import android.animation.ValueAnimator
import android.view.View
import android.view.animation.DecelerateInterpolator

/** Animate only the preview container; never retain or recreate the media player. */
internal fun bindPreviewExpansion(view: View, player: PreviewPlayer, onFraction: (Float) -> Unit) {
    var fraction = 0f
    var target = 0f
    var animation: ValueAnimator? = null
    player.onTransportChanged { playing ->
        val next = if (playing) 1f else 0f
        if (next != target) {
            target = next; animation?.cancel()
            animation = ValueAnimator.ofFloat(fraction, target).apply {
                duration = 220; interpolator = DecelerateInterpolator()
                addUpdateListener { fraction = it.animatedValue as Float; onFraction(fraction) }
                start()
            }
        }
    }
    view.addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
        override fun onViewAttachedToWindow(v: View) = Unit
        override fun onViewDetachedFromWindow(v: View) { animation?.cancel(); animation = null }
    })
}
