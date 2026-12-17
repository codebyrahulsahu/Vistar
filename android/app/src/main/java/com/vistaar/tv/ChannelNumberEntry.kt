package com.vistaar.tv

/** Numbers are those shown in the source list, not positions in a filtered category. */
internal fun matchChannelNumber(numbers: List<Int>, input: String): Int? {
    if (input.isEmpty() || input.any { it !in '0'..'9' }) return null
    val number = input.toIntOrNull()?.takeIf { it > 0 } ?: return null
    return numbers.indexOfFirst { it == number }.takeIf { it >= 0 }
}

/** One-based catalogue number to zero-based position, shared by inline and fullscreen keypads. */
internal fun universalChannelIndex(input: String, count: Int): Int? {
    if (input.isEmpty() || input.any { it !in '0'..'9' }) return null
    val number = input.toIntOrNull() ?: return null
    return if (number > 0 && number <= count) number - 1 else null
}
