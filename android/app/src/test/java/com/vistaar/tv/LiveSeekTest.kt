package com.vistaar.tv

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class LiveSeekTest {
    @Test fun seeksInTenSecondStepsWithinWindow() {
        assertEquals(20_000L, seekTarget(30_000, 80_000, -10_000, true))
        assertEquals(80_000L, seekTarget(75_000, 80_000, 10_000, true))
        assertEquals(0L, seekTarget(500, 80_000, -10_000, true))
    }
    @Test fun noSeekWithoutAWindow() {
        assertNull(seekTarget(600, -1, -10_000, true))
        assertNull(seekTarget(600, 80_000, -10_000, false))
    }
}
