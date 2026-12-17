package com.vistaar.tv

/** Preserve playlist priority, then configured fallbacks, without fetching a source twice. */
internal fun xmltvSourceOrder(primary: List<String>, fallbacks: List<String>): List<String> =
    (primary + fallbacks).map { it.trim() }
        .filter { it.startsWith("https://", ignoreCase = true) || it.startsWith("http://", ignoreCase = true) }
        .distinct()

/** Jio channels are eligible even when no M3U playlist has been cached. */
internal fun xmltvCandidateChannels(playlist: List<Channel>, jio: List<Channel>): List<Channel> =
    (playlist + jio).distinctBy { it.id }
