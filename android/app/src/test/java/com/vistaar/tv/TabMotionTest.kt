package com.vistaar.tv

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class TabMotionTest {
    @Test fun springStartsAtPreviousTabAndSettlesAtTarget() {
        assertEquals(1.0, tabSpringRemaining(0.0), 1e-9)
        assertTrue(abs(tabSpringRemaining(.45)) < .001)
    }
    @Test fun negativeTimeIsClamped() {
        assertEquals(1.0, tabSpringRemaining(-1.0), 1e-9)
    }
}
