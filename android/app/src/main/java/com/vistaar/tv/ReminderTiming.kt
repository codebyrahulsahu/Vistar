package com.vistaar.tv

/** Stable identity prevents duplicate reminders for the same channel and programme start. */
internal fun reminderKey(channelId: Long, startMs: Long): String = "$channelId:$startMs"

/** Returns the requested future notification time. Five minutes remains the default. */
internal fun reminderFireAt(startMs: Long, nowMs: Long, offsetMs: Long = 300_000L): Long? {
    if (offsetMs !in listOf(0L, 300_000L, 600_000L) || startMs <= offsetMs) return null
    return (startMs - offsetMs).takeIf { it > nowMs }
}
