package com.vistaar.tv

/** Only include channels with a known category exactly matching the current channel. */
internal fun browseChannels(channels: List<Channel>, current: Channel, freeCategories: List<String>, genres: Map<Int, String>): List<Channel> {
    fun category(ch: Channel): String? = if (ch.id < 0) freeCategories.getOrNull(-ch.lang - 1) else genres[ch.cat]
    val currentCategory = category(current)?.takeIf { it.isNotBlank() } ?: return emptyList()
    return channels.asSequence()
        .filter { it.id != current.id && category(it) == currentCategory }
        .distinctBy { it.id }
        .take(20)
        .toList()
}
