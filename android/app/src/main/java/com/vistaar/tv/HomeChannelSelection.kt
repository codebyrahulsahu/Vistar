package com.vistaar.tv

/** Retain the originating list's order, skip channels that are no longer available, and include the selected channel. */
internal fun homeSelectionOrder(selectedId: Long, requestedIds: List<Long>, availableIds: List<Long>): List<Long> {
    val available = availableIds.toHashSet()
    val ordered = requestedIds.distinct().filter { it in available }
    return if (selectedId in ordered || selectedId !in available) ordered else listOf(selectedId) + ordered
}
