package com.vistaar.tv

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class LiveResumeTest {
    @Test fun usesWallClockInsteadOfTheOldWindowOffset() {
        assertEquals(10_000L, liveResumeOffset(1_010_000L, 1_000_000L, 60_000L))
        assertEquals(0L, liveResumeOffset(990_000L, 1_000_000L, 60_000L))
    }
    @Test fun leavesDefaultPositionForInvalidOrFutureTimestamps() {
        assertNull(liveResumeOffset(1_070_000L, 1_000_000L, 60_000L))
        assertNull(liveResumeOffset(1_010_000L, -1L, 60_000L))
    }
}
