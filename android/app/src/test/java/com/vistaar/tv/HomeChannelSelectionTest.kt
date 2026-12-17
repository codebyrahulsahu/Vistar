package com.vistaar.tv

import org.junit.Assert.assertEquals
import org.junit.Test

class HomeChannelSelectionTest {
    @Test fun preservesRecentOrderAcrossSourcesAndDropsMissingChannels() {
        assertEquals(listOf(7L, -4L, 3L), homeSelectionOrder(-4, listOf(7, -4, 7, 9, 3), listOf(3, -4, 7)))
    }
    @Test fun addsSelectedChannelIfItsOriginListHasChanged() {
        assertEquals(listOf(-4L, 7L), homeSelectionOrder(-4, listOf(7), listOf(-4, 7)))
    }
    @Test fun doesNotInventAnUnavailableChannel() {
        assertEquals(listOf(7L), homeSelectionOrder(-4, listOf(7), listOf(7)))
    }
}
