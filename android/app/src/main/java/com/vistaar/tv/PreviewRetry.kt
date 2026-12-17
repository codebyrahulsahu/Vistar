package com.vistaar.tv

/** Silent retry backs off to avoid hammering an unavailable stream. */
internal fun previewRetryDelayMillis(attempt: Int): Long =
    (1_000L shl attempt.coerceIn(0, 4)).coerceAtMost(15_000L)
