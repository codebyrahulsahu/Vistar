package com.vistaar.tv

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class VideoDoubleTapTest {
    @Test fun seeksByTenSecondsOnEachHalf() {
        assertEquals(-10_000L, videoDoubleTapSeekDelta(20f, 30f, 200))
        assertEquals(10_000L, videoDoubleTapSeekDelta(150f, 160f, 200))
    }
    @Test fun ignoresCrossHalfAndInvalidTouches() {
        assertNull(videoDoubleTapSeekDelta(99f, 101f, 200))
        assertNull(videoDoubleTapSeekDelta(-1f, 1f, 200))
        assertNull(videoDoubleTapSeekDelta(0f, 0f, 0))
        assertNull(videoDoubleTapSeekDelta(200f, 199f, 200))
    }
}
