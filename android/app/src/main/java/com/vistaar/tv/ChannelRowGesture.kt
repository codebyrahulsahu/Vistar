package com.vistaar.tv

import android.view.GestureDetector
import android.view.MotionEvent
import android.view.View

/** Touch row: first tap previews; a second tap on the same row starts playback. */
internal fun View.installChannelRowGestures(onPreview: () -> Unit, onWatch: () -> Unit) {
    val detector = GestureDetector(context, object : GestureDetector.SimpleOnGestureListener() {
        override fun onDown(e: MotionEvent): Boolean = true
        override fun onSingleTapUp(e: MotionEvent): Boolean { onPreview(); return true }
        override fun onDoubleTap(e: MotionEvent): Boolean { onWatch(); return true }
        override fun onLongPress(e: MotionEvent) { if (isLongClickable) performLongClick() }
    }).apply { setIsLongpressEnabled(true) }
    setOnTouchListener { _, event -> detector.onTouchEvent(event) }
}
