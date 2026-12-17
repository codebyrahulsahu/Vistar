package com.vistaar.tv

/** Returns an adjacent position only when switching to a different channel is possible. */
internal fun adjacentChannelIndex(current: Int, count: Int, direction: Int): Int? {
    if (count <= 1 || current !in 0 until count || direction !in listOf(-1, 1)) return null
    return (current + direction + count) % count
}
