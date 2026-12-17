package com.vistaar.tv

import androidx.media3.common.C
import androidx.media3.common.Player

/** Stream-provided captions only; this does not synthesize or translate speech. */
internal object StreamCaptions {
    private const val KEY = "streamCaptionLanguage"
    fun language(): String? = when (val value = Store.prefs.getString(KEY, "auto")) {
        "auto", "hi", "en" -> value
        else -> null
    }
    fun select(player: Player?, language: String?) {
        val chosen = language?.takeIf { it == "auto" || it == "hi" || it == "en" }
        Store.prefs.edit().putString(KEY, chosen.orEmpty()).apply()
        player?.let { apply(it, chosen) }
    }
    fun apply(player: Player, language: String? = language()) {
        val params = player.trackSelectionParameters.buildUpon().clearOverridesOfType(C.TRACK_TYPE_TEXT)
            .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, language == null)
            .setPreferredTextLanguage(language?.takeIf { it != "auto" })
        player.trackSelectionParameters = params.build()
    }
}
