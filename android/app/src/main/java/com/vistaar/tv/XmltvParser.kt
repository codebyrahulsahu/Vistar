package com.vistaar.tv

import org.xmlpull.v1.XmlPullParser
import org.xmlpull.v1.XmlPullParserFactory
import java.io.InputStream
import java.util.Locale

internal data class XmltvParseStats(val channels: Int = 0, val matchedChannels: Int = 0, val programmes: Int = 0, val matchedProgrammes: Int = 0)

/** Streaming XMLTV reader. [emit] is called only for matched, current/future programmes. */
internal fun parseXmltv(input: InputStream, channels: List<Channel>, now: Long,
    onStats: (XmltvParseStats) -> Unit = {}, emit: (Long, Program) -> Unit): Int {
    val parser = XmlPullParserFactory.newInstance().newPullParser()
    parser.setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, false)
    // Do not process DTDs or resolve external entities from an untrusted feed.
    parser.setFeature(XmlPullParser.FEATURE_PROCESS_DOCDECL, false)
    parser.setInput(input, null)
    val matcher = XmltvChannelMatcher(channels)
    val ids = HashMap<String, List<Long>>()
    var rootSeen = false
    var emitted = 0
    var channelCount = 0; var matchedChannels = 0; var programmeCount = 0; var matchedProgrammes = 0
    var event = parser.eventType
    while (event != XmlPullParser.END_DOCUMENT) {
        if (event == XmlPullParser.START_TAG) {
            when (parser.name) {
                "tv" -> rootSeen = true
                "channel" -> {
                    channelCount++
                    check(rootSeen) { "Invalid XMLTV root" }
                    val xmlId = parser.getAttributeValue(null, "id").orEmpty().trim()
                    val names = ArrayList<String>()
                    val depth = parser.depth
                    while (parser.next() != XmlPullParser.END_DOCUMENT) {
                        if (parser.eventType == XmlPullParser.END_TAG && parser.depth == depth && parser.name == "channel") break
                        if (parser.eventType == XmlPullParser.START_TAG && parser.name == "display-name") names.add(parser.nextText())
                    }
                    if (xmlId.isNotEmpty()) {
                        val matched = matcher.match(xmlId, names)
                        if (matched.isNotEmpty()) matchedChannels++
                        ids[xmlId.lowercase(Locale.ROOT)] = matched
                    }
                }
                "programme" -> {
                    programmeCount++
                    check(rootSeen) { "Invalid XMLTV root" }
                    val target = ids[parser.getAttributeValue(null, "channel").orEmpty().trim().lowercase(Locale.ROOT)].orEmpty()
                    if (target.isEmpty()) {
                        val skipDepth = parser.depth
                        while (parser.next() != XmlPullParser.END_DOCUMENT) {
                            if (parser.eventType == XmlPullParser.END_TAG && parser.depth == skipDepth && parser.name == "programme") break
                        }
                        event = parser.next()
                        continue
                    }
                    val start = parser.getAttributeValue(null, "start")?.let(::parseXmltvTimestamp)
                    val stop = parser.getAttributeValue(null, "stop")?.let(::parseXmltvTimestamp)
                    val depth = parser.depth
                    var title = ""
                    var description = ""
                    while (parser.next() != XmlPullParser.END_DOCUMENT) {
                        if (parser.eventType == XmlPullParser.END_TAG && parser.depth == depth && parser.name == "programme") break
                        if (parser.eventType == XmlPullParser.START_TAG) when (parser.name) {
                            "title" -> { val text = parser.nextText(); if (title.isEmpty()) title = text }
                            "desc" -> { val text = parser.nextText(); if (description.isEmpty()) description = text }
                        }
                    }
                    if (target.isNotEmpty() && start != null && stop != null && stop > now && stop > start && title.isNotBlank()) {
                        matchedProgrammes++
                        val programme = Program(0L, title.trim(), "", start, stop, description.trim())
                        target.forEach { id -> emit(id, programme); emitted++ }
                    }
                }
            }
        }
        event = parser.next()
    }
    require(rootSeen) { "Invalid XMLTV document" }
    onStats(XmltvParseStats(channelCount, matchedChannels, programmeCount, matchedProgrammes))
    return emitted
}
