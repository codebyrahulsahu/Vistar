package com.vistaar.tv

/** Converts between a seekable media window and the inline scrubber's integer range. */
internal fun previewSeekProgress(positionMs: Long, durationMs: Long, max: Int = 1000): Int {
    if (durationMs <= 0 || max <= 0) return 0
    return (positionMs.coerceIn(0L, durationMs).toDouble() / durationMs * max).toInt().coerceIn(0, max)
}
internal fun previewSeekTarget(progress: Int, durationMs: Long, max: Int = 1000): Long? {
    if (durationMs <= 0 || max <= 0) return null
    return (durationMs.toDouble() * progress.coerceIn(0, max) / max).toLong().coerceIn(0L, durationMs)
}
