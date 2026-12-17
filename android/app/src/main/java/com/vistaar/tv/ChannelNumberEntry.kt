package com.vistaar.tv

/** Numbers are those shown in the source list, not positions in a filtered category. */
internal fun matchChannelNumber(numbers: List<Int>, input: String): Int? {
    if (input.isEmpty() || input.any { it !in '0'..'9' }) return null
    val number = input.toIntOrNull()?.takeIf { it > 0 } ?: return null
    return numbers.indexOfFirst { it == number }.takeIf { it >= 0 }
}
