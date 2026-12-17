package com.vistaar.tv

/** Milliseconds behind the seekable window end; null when the window is not known. */
internal fun behindLiveWindow(duration: Long, position: Long, seekable: Boolean): Long? {
    if (!seekable || duration <= 0 || position < 0) return null
    return (duration - position.coerceAtMost(duration)).coerceAtLeast(0)
}
