package com.vistaar.tv

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone

class XmltvMatchingTest {
    @Test fun timestampHonoursNumericTimeZone() {
        val utc = SimpleDateFormat("yyyy-MM-dd HH:mm:ss Z", Locale.US).apply { timeZone = TimeZone.getTimeZone("UTC") }
        val expected = utc.parse("2026-12-17 03:30:00 +0000")!!.time
        assertEquals(expected, parseXmltvTimestamp("20261217090000 +0530"))
        assertEquals(expected, parseXmltvTimestamp("20261217033000 +0000"))
        assertNull(parseXmltvTimestamp("20261217090000"))
        assertNull(parseXmltvTimestamp("20260230090000 +0530"))
    }
    @Test fun idsTakePriorityAndNameFallbackRejectsAmbiguity() {
        fun ch(id: Long, name: String, tvgId: String = "") = Channel(id, name, 0, 0, false, "", tvgId = tvgId)
        val match = XmltvChannelMatcher(listOf(ch(1, "Music HD", "station.in"), ch(2, "Other TV"), ch(3, "Duplicate HD"), ch(4, "Duplicate SD")))
        assertEquals(listOf(1L), match.match("STATION.IN", listOf("Other")))
        assertEquals(listOf(2L), match.match("unknown", listOf("Other SD")))
        assertEquals(emptyList<Long>(), match.match("unknown", listOf("Duplicate")))
        assertEquals("ndtv", normalizeXmltvName("NDTV"))
        assertEquals("9x jalwa", normalizeXmltvName("9X Jalwa HD"))
    }
    @Test fun matchesJioAndFreeCopiesFromRealWorldFeedNames() {
        val free = Channel(-1, "9XM", 0, -1, false, "", tvgId = "9XM.in")
        val jio = Channel(101, "9XM", 0, 1, false, "")
        val magic = Channel(102, "Big Magic", 0, 1, false, "")
        val matcher = XmltvChannelMatcher(listOf(free, jio, magic))
        assertEquals(listOf(-1L, 101L), matcher.match("9XM.in@SD", listOf("9XM")))
        assertEquals(listOf(102L), matcher.match("BigMagic.in@SD", listOf("Big Magic")))
        assertEquals(listOf(102L), matcher.match("JIO_102", listOf("Renamed channel")))
        assertEquals(listOf(-1L, 101L), matcher.match("9XM.IN", listOf("9XM")))
    }
    @Test fun nameFallbackIgnoresPunctuationAndSpacing() {
        val matcher = XmltvChannelMatcher(listOf(Channel(2, "Big Magic", 0, 0, false, "")))
        assertEquals(listOf(2L), matcher.match("unknown", listOf("Big-Magic HD")))
    }

    @Test fun headerSourcePriorityAndList() {
        assertEquals(listOf("https://one.test/epg.xml", "https://two.test/epg.xml"), xmltvHeaderUrls("#EXTM3U x-tvg-url=\"https://one.test/epg.xml, https://two.test/epg.xml\"\n#EXTINF:-1,TV"))
    }
    @Test fun currentNextAndExpiredAreHalfOpen() {
        fun show(start: Long, end: Long) = Program(start, "show", "", start, end)
        val window = selectXmltvWindow(listOf(show(0, 10), show(10, 20), show(40, 50), show(25, 30)), 20)
        assertNull(window.current)
        assertEquals(25L, window.next?.start)
        assertEquals(10L, selectXmltvWindow(listOf(show(10, 20)), 10).current?.start)
        assertNull(selectXmltvWindow(listOf(show(10, 20)), 20).current)
    }
}
