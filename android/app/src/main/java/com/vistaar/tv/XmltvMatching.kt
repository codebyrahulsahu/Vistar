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

/** Match each source independently so a free and a Jio copy of the same channel can both receive EPG. */
internal class XmltvChannelMatcher(channels: List<Channel>) {
    private fun nameKey(value: String) = normalizeXmltvName(value).replace(" ", "")
    private val byId = channels.filter { it.tvgId.isNotBlank() }.groupBy { it.tvgId.trim().lowercase(Locale.ROOT) }
    private val byName = channels.groupBy { nameKey(it.name) }
    private val jioById = channels.filter { it.id > 0 }.associateBy { it.id }

    fun match(xmlId: String, displayNames: List<String>): List<Long> {
        val normalizedId = xmlId.trim().lowercase(Locale.ROOT)
        // The India XMLTV feed uses jio_<channel_id> when it has no external XMLTV ID.
        val nativeJio = normalizedId.takeIf { it.startsWith("jio_") }?.removePrefix("jio_")?.toLongOrNull()?.let { jioById[it] }
        val exact = (byId[normalizedId].orEmpty() + listOfNotNull(nativeJio)).distinctBy { it.id }
        val exactNames = exact.map { nameKey(it.name) }.toSet()
        val nameCandidates = displayNames.asSequence().map { name -> name to nameKey(name) }
            .filter { (_, key) -> key.isNotEmpty() && (exact.isEmpty() || key in exactNames) }
            .mapNotNull { (name, key) ->
                val group = byName[key] ?: return@mapNotNull null
                val resolved = group.groupBy { it.id < 0 }.values.flatMap { sameSource ->
                    val distinct = sameSource.distinctBy { it.id }
                    if (distinct.size <= 1) distinct
                    else distinct.filter { it.name.trim().equals(name.trim(), ignoreCase = true) }.takeIf { it.size == 1 }.orEmpty()
                }
                resolved.takeIf { it.isNotEmpty() }
            }.firstOrNull().orEmpty()
        return (exact + nameCandidates).map { it.id }.distinct()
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
