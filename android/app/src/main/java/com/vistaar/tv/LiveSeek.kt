package com.vistaar.tv

/** Avoid seeking out of the provider's currently available window. */
internal fun seekTarget(position: Long, duration: Long, delta: Long, seekable: Boolean): Long? {
    if (!seekable || duration <= 0 || position < 0) return null
    return (position.coerceAtMost(duration) + delta).coerceIn(0, duration)
}
