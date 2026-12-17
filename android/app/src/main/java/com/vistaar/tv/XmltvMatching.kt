package com.vistaar.tv

import java.text.SimpleDateFormat
import java.text.ParsePosition
import java.util.Locale
import java.util.TimeZone

/** XMLTV timestamps with explicit numeric offsets; ambiguous local timestamps are rejected. */
internal fun parseXmltvTimestamp(value: String): Long? {
    val text = value.trim()
    if (!Regex("^\\d{14}\\s+[+-]\\d{4}$").matches(text)) return null
    val parser = SimpleDateFormat("yyyyMMddHHmmss Z", Locale.US).apply {
        isLenient = false
        timeZone = TimeZone.getTimeZone("UTC")
    }
    val position = ParsePosition(0)
    val date = parser.parse(text, position) ?: return null
    return date.time.takeIf { position.index == text.length }
}

/** Normalize labels for comparison only; display names and persisted IDs are never modified. */
internal fun normalizeXmltvName(value: String): String {
    var name = value.lowercase(Locale.ROOT).trim()
    // Remove comparison-only suffixes before punctuation is stripped, so "+1" is not mistaken for "1".
    val suffix = Regex("(?:\\s|[._-])*(?:\\+1|hd|sd|in|tv)\\s*$", RegexOption.IGNORE_CASE)
    while (true) {
        val match = suffix.find(name) ?: break
        // Alphabetic suffixes require a word boundary; e.g. do not turn "Music Television" into another name.
        if (match.range.first == match.range.last + 1 || match.range.first == 0) break
        val start = match.range.first
        if (start > 0 && name[start].isLetterOrDigit() && name[start - 1].isLetterOrDigit()) break
        name = name.substring(0, start).trimEnd()
    }
    return name.replace(Regex("[^\\p{L}\\p{N}]+"), " ").trim().replace(Regex("\\s+"), " ")
}

/** Exact playlist tvg-id takes precedence. Ambiguous names are not guessed. */
internal class XmltvChannelMatcher(channels: List<Channel>) {
    private val byId = channels.filter { it.tvgId.isNotBlank() }.groupBy { it.tvgId.trim().lowercase(Locale.ROOT) }
    private val byName = channels.groupBy { normalizeXmltvName(it.name) }

    fun match(xmlId: String, displayNames: List<String>): List<Long> {
        val exact = byId[xmlId.trim().lowercase(Locale.ROOT)]
        if (exact != null) return exact.map { it.id }.distinct()
        val candidates = displayNames.asSequence().map(::normalizeXmltvName).filter { it.isNotEmpty() }
            .mapNotNull { name -> byName[name]?.takeIf { it.map { ch -> ch.id }.distinct().size == 1 }?.firstOrNull() }
            .map { it.id }.distinct().toList()
        return if (candidates.size == 1) candidates else emptyList()
    }
}

/** Playlist header XMLTV URLs in declared priority order. */
internal fun xmltvHeaderUrls(playlist: String): List<String> {
    val header = playlist.lineSequence().firstOrNull { it.trim().startsWith("#EXTM3U", ignoreCase = true) } ?: return emptyList()
    val pattern = Regex("""(?:^|\s)(?:x-tvg-url|url-tvg)\s*=\s*"([^"]*)""", RegexOption.IGNORE_CASE)
    return pattern.findAll(header).flatMap { it.groupValues[1].split(',').asSequence() }
        .map { it.trim() }.filter { it.startsWith("https://", true) || it.startsWith("http://", true) }.distinct().toList()
}

internal data class XmltvWindow(val current: Program?, val next: Program?)

/** SQL cache consumers use the same half-open interval semantics for current and next. */
internal fun selectXmltvWindow(programmes: List<Program>, now: Long): XmltvWindow {
    val valid = programmes.filter { it.end > now && it.end > it.start }
    return XmltvWindow(
        valid.filter { it.start <= now && now < it.end }.maxByOrNull { it.start },
        valid.filter { it.start > now }.minByOrNull { it.start }
    )
}
