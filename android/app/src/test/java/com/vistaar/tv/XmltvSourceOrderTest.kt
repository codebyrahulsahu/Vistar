package com.vistaar.tv

import org.junit.Assert.assertEquals
import org.junit.Test

class XmltvSourceOrderTest {
    @Test fun supportsJioOnlyAndCombinedChannelCatalogues() {
        val free = Channel(-1, "9XM", 0, -1, false, "")
        val jio = Channel(1, "9XM", 0, 1, false, "")
        assertEquals(listOf(jio), xmltvCandidateChannels(emptyList(), listOf(jio)))
        assertEquals(listOf(free, jio), xmltvCandidateChannels(listOf(free), listOf(jio, jio)))
    }
    @Test fun playlistSourcesPrecedeFallbacksAndDuplicatesAreRemoved() {
        assertEquals(listOf("https://primary/guide", "https://fallback/guide"),
            xmltvSourceOrder(listOf(" https://primary/guide ", "file:///local"), listOf("https://primary/guide", "https://fallback/guide")))
    }
}
