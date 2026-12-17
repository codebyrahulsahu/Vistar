package com.vistaar.tv

/** Normalize a wholly numeric spoken query without rewriting channel names. */
internal fun normalizeVoiceNumber(text: String): String {
    val digits = mapOf("zero" to "0", "oh" to "0", "one" to "1", "two" to "2", "three" to "3", "four" to "4", "five" to "5", "six" to "6", "seven" to "7", "eight" to "8", "nine" to "9", "शून्य" to "0", "एक" to "1", "दो" to "2", "तीन" to "3", "चार" to "4", "पांच" to "5", "पाँच" to "5", "छह" to "6", "सात" to "7", "आठ" to "8", "नौ" to "9")
    val parts = text.trim().lowercase(java.util.Locale.ROOT).split(Regex("\\s+"))
    if (parts.isEmpty() || parts.any { it !in digits && !it.all(Char::isDigit) }) return text
    return parts.joinToString("") { digits[it] ?: it }
}
