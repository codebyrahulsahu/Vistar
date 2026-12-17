package com.vistaar.tv

/** Caps only the lightweight preview; playing mode lets adaptive selection use available quality. */
internal fun previewVideoLimit(fullPlayback: Boolean, previewWidth: Int, previewHeight: Int): Pair<Int, Int> =
    if (fullPlayback) Int.MAX_VALUE to Int.MAX_VALUE else previewWidth to previewHeight

/** Preview stays silent; an explicit mute preference applies when playing at full quality. */
internal fun previewVolume(fullPlayback: Boolean, muted: Boolean): Float = if (fullPlayback && !muted) 1f else 0f
