package com.vistaar.tv

internal enum class PipCommand { PREVIOUS, TOGGLE, NEXT }

/** Reject unknown broadcast payloads instead of treating them as playback commands. */
internal fun pipCommand(value: String?): PipCommand? = when (value) {
    "previous" -> PipCommand.PREVIOUS
    "toggle" -> PipCommand.TOGGLE
    "next" -> PipCommand.NEXT
    else -> null
}
