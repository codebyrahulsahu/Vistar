package com.vistaar.tv

import org.junit.Assert.assertEquals
import org.junit.Test

class XmltvSourceOrderTest {
    @Test fun playlistSourcesPrecedeFallbacksAndDuplicatesAreRemoved() {
        assertEquals(listOf("https://primary/guide", "https://fallback/guide"),
            xmltvSourceOrder(listOf(" https://primary/guide ", "file:///local"), listOf("https://primary/guide", "https://fallback/guide")))
    }
}
