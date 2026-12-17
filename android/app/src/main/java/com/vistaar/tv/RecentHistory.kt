package com.vistaar.tv

/** Keep pins intact while limiting the unpinned part of local watch history. */
internal fun updateRecentHistory(current: List<Long>, watched: Long, pinned: Set<Long>, limit: Int = 10): List<Long> {
    var unpinned = 0
    return (listOf(watched) + current.filter { it != watched }).filter { id ->
        if (id in pinned) true else { unpinned++; unpinned <= limit }
    }
}
