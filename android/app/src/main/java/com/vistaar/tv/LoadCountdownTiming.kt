package com.vistaar.tv

/** Null before the initial delay, then the remaining countdown in milliseconds. */
internal fun loadCountdownRemaining(elapsedMs: Long): Long? =
    if (elapsedMs < 1500L) null else (11_500L - elapsedMs).coerceIn(0L, 10_000L)
