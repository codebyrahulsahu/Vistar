package com.vistaar.tv

/** Channel names/numbers and programme titles are all searchable, ignoring case. */
internal fun guideMatches(query: String, channel: String, number: Int, titles: List<String>): Boolean {
    val term = query.trim()
    return term.isEmpty() || channel.contains(term, ignoreCase = true) ||
        number.toString().contains(term) || titles.any { it.contains(term, ignoreCase = true) }
}
