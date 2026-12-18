package com.vistaar.tv

import android.util.Base64

/** Small persistent library of user-added M3U playlists. The active URL remains Store.playlistUrl. */
internal data class SavedPlaylist(val name: String, val url: String)

internal object PlaylistLibrary {
    private const val KEY = "savedPlaylists"

    fun all(): List<SavedPlaylist> = runCatching {
        Store.prefs.getString(KEY, "").orEmpty().lineSequence().filter { it.isNotBlank() }.mapNotNull { row ->
            val parts = row.split("|", limit = 2)
            if (parts.size != 2) null else SavedPlaylist(
                String(Base64.decode(parts[0], Base64.DEFAULT), Charsets.UTF_8),
                String(Base64.decode(parts[1], Base64.DEFAULT), Charsets.UTF_8)
            )
        }.filter { it.name.isNotBlank() && it.url.isNotBlank() }.toList()
    }.getOrDefault(emptyList())

    fun add(name: String, url: String) {
        val cleanName = name.trim().ifEmpty { url.substringAfterLast('/').ifBlank { "My Playlist" } }
        val updated = all().filterNot { it.url == url } + SavedPlaylist(cleanName, url)
        val encoded = updated.joinToString("\n") {
            Base64.encodeToString(it.name.toByteArray(Charsets.UTF_8), Base64.NO_WRAP) + "|" +
                Base64.encodeToString(it.url.toByteArray(Charsets.UTF_8), Base64.NO_WRAP)
        }
        Store.prefs.edit().putString(KEY, encoded).apply()
    }

    fun remove(url: String) {
        val encoded = all().filterNot { it.url == url }.joinToString("\n") {
            Base64.encodeToString(it.name.toByteArray(Charsets.UTF_8), Base64.NO_WRAP) + "|" +
                Base64.encodeToString(it.url.toByteArray(Charsets.UTF_8), Base64.NO_WRAP)
        }
        Store.prefs.edit().putString(KEY, encoded).apply()
    }
}