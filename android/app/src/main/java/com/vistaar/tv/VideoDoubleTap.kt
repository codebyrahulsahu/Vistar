package com.vistaar.tv

/** Only a double tap on the same half of a nonempty video viewport is a seek. */
internal fun videoDoubleTapSeekDelta(firstX: Float, secondX: Float, width: Int): Long? {
    if (width <= 0 || firstX < 0f || secondX < 0f || firstX >= width || secondX >= width) return null
    val firstLeft = firstX < width / 2f
    if (firstLeft != (secondX < width / 2f)) return null
    return if (firstLeft) -10_000L else 10_000L
}
