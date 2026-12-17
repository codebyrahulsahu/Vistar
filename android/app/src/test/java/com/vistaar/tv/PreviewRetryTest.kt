package com.vistaar.tv

import org.junit.Assert.assertEquals
import org.junit.Test

class PreviewRetryTest {
    @Test fun backsOffAndCapsTheDelay() {
        assertEquals(listOf(1000L, 2000L, 4000L, 8000L, 15000L, 15000L), (0..5).map(::previewRetryDelayMillis))
        assertEquals(1000L, previewRetryDelayMillis(-1))
    }
}
