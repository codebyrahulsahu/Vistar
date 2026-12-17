package com.vistaar.tv

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SearchChannelNumberTest {
    @Test fun matchesOnlyValidChannelNumbers() {
        assertTrue(searchMatchesChannelNumber(" 068 ", 68))
        assertFalse(searchMatchesChannelNumber("6", 68))
        assertFalse(searchMatchesChannelNumber("News 68", 68))
        assertFalse(searchMatchesChannelNumber("0", 0))
        assertFalse(searchMatchesChannelNumber("9999999999999", 68))
    }
}
