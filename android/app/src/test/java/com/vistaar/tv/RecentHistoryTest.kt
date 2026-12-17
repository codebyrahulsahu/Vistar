package com.vistaar.tv

import org.junit.Assert.assertEquals
import org.junit.Test

class RecentHistoryTest {
    @Test fun movesWatchedToFrontAndKeepsOnlyTenUnpinned() {
        assertEquals(listOf(7L) + (1L..6L).toList() + (8L..10L).toList(),
            updateRecentHistory((1L..15L).toList(), 7L, emptySet()))
    }
    @Test fun neverDropsPinnedHistoryWhenTrimming() {
        assertEquals(listOf(20L) + (1L..9L).toList() + listOf(15L),
            updateRecentHistory((1L..15L).toList(), 20L, setOf(15L)))
    }
}
