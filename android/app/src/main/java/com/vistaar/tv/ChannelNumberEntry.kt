package com.vistaar.tv

/** Numbers are those shown in the source list, not positions in a filtered category. */
internal fun matchChannelNumber(numbers: List<Int>, input: String): Int? {
    if (input.isEmpty() || input.any { it !in '0'..'9' }) return null
    val normalized = input.dropWhile { it == '0' }
    if (normalized.isEmpty()) return null
    return numbers.indexOfFirst { it > 0 && it.toString() == normalized }.takeIf { it >= 0 }
}
