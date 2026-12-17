package com.vistaar.tv

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ChannelTapTrackerTest {
    @Test fun doubleTapMustBeSameChannelWithinTimeout() {
        val taps = ChannelTapTracker(300)
        assertFalse(taps.tap(10, 1000))
        assertTrue(taps.tap(10, 1250))
        assertFalse(taps.tap(10, 1300)) // a third tap starts a new gesture
        assertFalse(taps.tap(11, 1350))
        assertFalse(taps.tap(11, 1700)) // too late
        assertTrue(taps.tap(11, 2000)) // inclusive timeout
    }

    @Test fun resetAndClockReversalStartNewGesture() {
        val taps = ChannelTapTracker(300)
        assertFalse(taps.tap(1, 1000))
        taps.reset()
        assertFalse(taps.tap(1, 1100))
        assertFalse(taps.tap(1, 900))
        assertTrue(taps.tap(1, 1000))
    }
}
