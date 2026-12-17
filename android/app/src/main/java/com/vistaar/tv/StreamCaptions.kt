package com.vistaar.tv

import androidx.media3.common.C
import androidx.media3.common.Player

/** Embedded subtitle preference only. This does not synthesize or translate speech. */
internal object StreamCaptions {
    private const val KEY = "streamCaptionLanguage"
    fun language(): String? = Store.prefs.getString(KEY, "").orEmpty().takeIf { it == "hi" || it == "en" }
    fun select(player: Player?, language: String?) {
        val chosen = language?.takeIf { it == "hi" || it == "en" }
        Store.prefs.edit().putString(KEY, chosen.orEmpty()).apply()
        player?.let { apply(it, chosen) }
    }
    fun apply(player: Player, language: String? = language()) {
        val params = player.trackSelectionParameters.buildUpon().clearOverridesOfType(C.TRACK_TYPE_TEXT)
            .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, language == null)
            .setPreferredTextLanguage(language)
        player.trackSelectionParameters = params.build()
    }
}
