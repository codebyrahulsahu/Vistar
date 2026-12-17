package com.vistaar.tv

import android.app.Activity
import android.view.OrientationEventListener

/** Enter landscape only after a physical portrait-to-landscape rotation while the preview is active. */
internal class InlineOrientation(activity: Activity, private val active: () -> Boolean, private val open: () -> Unit) {
    private var armed = false
    private var opening = false
    private val listener = object : OrientationEventListener(activity) {
        override fun onOrientationChanged(degrees: Int) {
            if (isPhysicalPortrait(degrees)) armed = true
            else if (armed && isPhysicalLandscape(degrees) && !opening && active()) {
                armed = false; opening = true; open()
            }
        }
    }
    fun resume() { armed = false; opening = false; if (listener.canDetectOrientation()) listener.enable() }
    fun pause() { listener.disable(); armed = false }
}
