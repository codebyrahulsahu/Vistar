package com.vistaar.tv

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class GuideFilteringTest {
    @Test fun findsChannelNumberAndProgrammeTitle() {
        val shows = listOf("Morning Headlines", "Market Watch")
        assertTrue(guideMatches("", "Sunrise News", 101, shows))
        assertTrue(guideMatches("sunrise", "Sunrise News", 101, shows))
        assertTrue(guideMatches("101", "Sunrise News", 101, shows))
        assertTrue(guideMatches(" MARKET ", "Sunrise News", 101, shows))
        assertFalse(guideMatches("cricket", "Sunrise News", 101, shows))
    }
}
