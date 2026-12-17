package com.vistaar.tv

import org.json.JSONArray
import org.json.JSONObject
import java.text.ParsePosition
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale

internal data class ScheduleChannel(val id: Long, val epgId: String, val slug: String, val number: Int, val name: String)

/** Supports epoch seconds/millis, ISO timestamps, and local clock times on the selected day. */
internal fun scheduleTime(raw: String, day: Long): Long? {
    val value = raw.trim()
    if (value.isEmpty()) return null
    value.toLongOrNull()?.let { n -> return if (n in 1..99_999_999_999L) n * 1000 else n.takeIf { it > 0 } }
    for (pattern in listOf("yyyy-MM-dd'T'HH:mm:ss.SSSXXX", "yyyy-MM-dd'T'HH:mm:ssXXX", "yyyy-MM-dd'T'HH:mm:ss", "yyyy-MM-dd HH:mm:ss")) {
        val parser = SimpleDateFormat(pattern, Locale.US).apply { isLenient = false }
        val pos = ParsePosition(0)
        val parsed = parser.parse(value, pos)
        if (parsed != null && pos.index == value.length) return parsed.time
    }
    for (pattern in listOf("HH:mm:ss", "HH:mm", "h:mm a")) {
        val parser = SimpleDateFormat(pattern, Locale.US).apply { isLenient = false }
        val pos = ParsePosition(0); val time = parser.parse(value, pos) ?: continue
        if (pos.index != value.length) continue
        val parts = Calendar.getInstance().apply { timeInMillis = time.time }
        return Calendar.getInstance().apply {
            timeInMillis = day; set(Calendar.HOUR_OF_DAY, parts.get(Calendar.HOUR_OF_DAY)); set(Calendar.MINUTE, parts.get(Calendar.MINUTE)); set(Calendar.SECOND, parts.get(Calendar.SECOND)); set(Calendar.MILLISECOND, 0)
        }.timeInMillis
    }
    return null
}

/** Reject contradictory explicit IDs; unnamed entries are accepted only from the ID-scoped endpoint. */
internal fun parseScheduleResponse(entries: JSONArray?, channel: ScheduleChannel, day: Long): List<Program> {
    if (entries == null) return emptyList()
    fun JSONObject.first(vararg keys: String): String = keys.asSequence().map { optString(it, "").trim() }.firstOrNull { it.isNotEmpty() && it != "null" }.orEmpty()
    val wantedIds = setOf(channel.id.toString(), channel.epgId.trim().lowercase(Locale.ROOT)).filter { it.isNotEmpty() }.toSet()
    fun nameKey(name: String): String = normalizeXmltvName(name.replace(Regex("\\s*\\((?:india|in)\\)\\s*$", RegexOption.IGNORE_CASE), "")).replace(" ", "")
    val channelName = nameKey(channel.name)
    return (0 until entries.length()).mapNotNull { i ->
        val row = entries.optJSONObject(i) ?: return@mapNotNull null
        val id = row.first("channel_id", "channelId", "epg_channel_id").lowercase(Locale.ROOT)
        val name = row.first("channel_name", "channelName")
        val number = row.first("channel_number", "channelNumber", "channel_order").toIntOrNull()
        val matches = when {
            id.isNotEmpty() -> id in wantedIds
            name.isNotEmpty() -> channelName.isNotEmpty() && nameKey(name) == channelName
            number != null -> channel.number > 0 && number == channel.number
            else -> true // getepg was explicitly scoped to channel.id
        }
        if (!matches) return@mapNotNull null
        val startRaw = row.first("startEpoch", "start", "start_time", "startTime")
        val endRaw = row.first("endEpoch", "end", "end_time", "endTime")
        val start = scheduleTime(startRaw, day) ?: return@mapNotNull null
        var end = scheduleTime(endRaw, day) ?: return@mapNotNull null
        if (end <= start && endRaw.contains(':') && !endRaw.contains('-') && !endRaw.contains('T')) {
            end = Calendar.getInstance().apply { timeInMillis = end; add(Calendar.DAY_OF_YEAR, 1) }.timeInMillis
        }
        val title = row.first("showname", "title", "name")
        if (end <= start || title.isEmpty()) return@mapNotNull null
        Program(row.optLong("srno"), title, row.optString("showtime"), start, end, row.optString("description"), row.optBoolean("isCatchupAvailable"))
    }.sortedBy { it.start }
}
