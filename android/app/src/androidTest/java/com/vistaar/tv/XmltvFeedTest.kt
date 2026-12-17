package com.vistaar.tv

import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Test
import org.junit.runner.RunWith
import java.io.ByteArrayInputStream

@RunWith(AndroidJUnit4::class)
class XmltvFeedTest {
    @Test fun realFeedShapeMatchesBothSourcesAndSkipsExpired() {
        val xml = """<?xml version="1.0" encoding="UTF-8"?>
            <tv><channel id="9XM.in@SD"><display-name lang="en">9XM</display-name></channel>
            <channel id="BigMagic.in@SD"><display-name lang="en">Big Magic</display-name></channel>
            <channel id="other"><display-name>Other</display-name></channel>
            <programme start="20261217090000 +0530" stop="20261217100000 +0530" channel="9XM.in@SD"><title>Music</title></programme>
            <programme start="20261217033000 +0000" stop="20261217043000 +0000" channel="BigMagic.in@SD"><title>Show</title></programme>
            <programme start="20261216030000 +0000" stop="20261216040000 +0000" channel="9XM.in@SD"><title>Old</title></programme>
            <programme start="20261217033000 +0000" stop="20261217043000 +0000" channel="other"><title>Unmatched</title></programme></tv>""".trimIndent()
        val channels = listOf(Channel(-1, "9XM", 0, -1, false, "", tvgId = "9XM.in"), Channel(101, "9XM", 0, 1, false, ""), Channel(102, "Big Magic", 0, 1, false, ""))
        val results = mutableListOf<Pair<Long, Program>>()
        var stats = XmltvParseStats()
        val now = parseXmltvTimestamp("20261217034500 +0000")!!
        val count = parseXmltv(ByteArrayInputStream(xml.toByteArray()), channels, now, { stats = it }) { id, p -> results.add(id to p) }
        assertEquals(3, count); assertEquals(4, stats.programmes); assertEquals(2, stats.matchedProgrammes)
        assertEquals(setOf(-1L, 101L, 102L), results.map { it.first }.toSet())
        assertEquals(parseXmltvTimestamp("20261217033000 +0000"), results.first().second.start)
        assertNotNull(selectXmltvWindow(results.filter { it.first == 102L }.map { it.second }, now).current)
    }
}
