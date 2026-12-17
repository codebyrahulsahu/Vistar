package com.vistaar.tv

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class LoadCountdownTimingTest {
    @Test fun beginsAfterDelayAndExpiresTenSecondsLater() {
        assertNull(loadCountdownRemaining(1499))
        assertEquals(10_000L, loadCountdownRemaining(1500))
        assertEquals(5_000L, loadCountdownRemaining(6500))
        assertEquals(1L, loadCountdownRemaining(11_499))
        assertEquals(0L, loadCountdownRemaining(11_500))
        assertEquals(0L, loadCountdownRemaining(12_000))
    }
}
