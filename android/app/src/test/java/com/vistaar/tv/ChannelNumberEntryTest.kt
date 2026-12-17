package com.vistaar.tv

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ChannelNumberEntryTest {
    @Test fun matchesDisplayedNumbersWithinActiveList() {
        val numbers = listOf(68, 2, 1001)
        assertEquals(0, matchChannelNumber(numbers, "68"))
        assertEquals(1, matchChannelNumber(numbers, "002"))
        assertEquals(2, matchChannelNumber(numbers, "1001"))
        assertNull(matchChannelNumber(numbers, "1"))
    }
    @Test fun universalIndexIsSharedAcrossAllSources() {
        assertEquals(0, universalChannelIndex("1", 3))
        assertEquals(2, universalChannelIndex("003", 3))
        assertNull(universalChannelIndex("0", 3))
        assertNull(universalChannelIndex("4", 3))
        assertNull(universalChannelIndex("-1", 3))
        assertNull(universalChannelIndex("999999999999999", 3))
    }
    @Test fun invalidAndMissingNumbersDoNotTune() {
        assertNull(matchChannelNumber(emptyList(), "1"))
        assertNull(matchChannelNumber(listOf(0), "0"))
        assertNull(matchChannelNumber(listOf(1), ""))
        assertNull(matchChannelNumber(listOf(1), "1a"))
        assertNull(matchChannelNumber(listOf(1), "999999999999999"))
    }
}
