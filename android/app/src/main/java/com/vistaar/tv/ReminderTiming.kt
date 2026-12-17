package com.vistaar.tv

/** Stable identity prevents duplicate reminders for the same channel and programme start. */
internal fun reminderKey(channelId: Long, startMs: Long): String = "$channelId:$startMs"

/** Only future five-minute warnings are scheduled; late or invalid shows never fire. */
internal fun reminderFireAt(startMs: Long, nowMs: Long): Long? {
    if (startMs <= 300_000L) return null
    return (startMs - 300_000L).takeIf { it > nowMs }
}
