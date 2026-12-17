package com.vistaar.tv

/** Use the channel number displayed in the channel list, without changing text matching. */
internal fun searchMatchesChannelNumber(query: String, number: Int): Boolean {
    val text = query.trim()
    return number > 0 && text.isNotEmpty() && text.all { it in '0'..'9' } && text.toIntOrNull() == number
}
