package com.vistaar.tv

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PreviewSeekTest {
    @Test fun mapsSeekableWindowToScrubber() {
        assertEquals(500, previewSeekProgress(30_000L, 60_000L))
        assertEquals(0, previewSeekProgress(-1L, 60_000L))
        assertEquals(1000, previewSeekProgress(70_000L, 60_000L))
        assertEquals(0, previewSeekProgress(5L, 0L))
    }
    @Test fun mapsScrubberToWindowAndClamps() {
        assertEquals(30_000L, previewSeekTarget(500, 60_000L))
        assertEquals(0L, previewSeekTarget(-10, 60_000L))
        assertEquals(60_000L, previewSeekTarget(2000, 60_000L))
        assertNull(previewSeekTarget(500, 0L))
        assertNull(previewSeekTarget(500, 60_000L, 0))
    }
}
