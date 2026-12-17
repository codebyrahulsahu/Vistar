package com.vistaar.tv

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class AdjacentChannelTest {
    @Test fun movesAndWrapsInActiveList() {
        assertEquals(1, adjacentChannelIndex(0, 3, 1))
        assertEquals(0, adjacentChannelIndex(2, 3, 1))
        assertEquals(2, adjacentChannelIndex(0, 3, -1))
        assertEquals(1, adjacentChannelIndex(2, 3, -1))
    }
    @Test fun ignoresEmptySingleAndInvalidInput() {
        assertNull(adjacentChannelIndex(0, 0, 1))
        assertNull(adjacentChannelIndex(0, 1, -1))
        assertNull(adjacentChannelIndex(-1, 3, 1))
        assertNull(adjacentChannelIndex(0, 3, 0))
    }
}
