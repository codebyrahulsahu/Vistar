package com.vistaar.tv

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class LiveWindowTest {
    @Test fun measuresOffsetAndClampsAtEdge() {
        assertEquals(15_000L, behindLiveWindow(60_000, 45_000, true) ?: -1L)
        assertEquals(0L, behindLiveWindow(60_000, 80_000, true) ?: -1L)
    }
    @Test fun rejectsUnknownAndUnseekableWindows() {
        assertNull(behindLiveWindow(-1, 0, true))
        assertNull(behindLiveWindow(60_000, -1, true))
        assertNull(behindLiveWindow(60_000, 10, false))
    }
}
