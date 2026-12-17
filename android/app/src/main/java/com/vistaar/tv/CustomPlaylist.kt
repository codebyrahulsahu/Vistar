package com.vistaar.tv

import android.os.Handler
import android.os.Looper
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.URI
import java.security.MessageDigest
import java.util.concurrent.Executors

/** A separate, locally cached playlist; it never replaces the built-in Free TV list. */
internal object CustomPlaylist {
    private const val URL = "customPlaylistUrl"
    private const val LABEL = "customPlaylistLabel"
    private val worker = Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())
    private var cachedUrl = ""
    private var cached: Pair<List<Channel>, List<String>> = emptyList<Channel>() to emptyList()
    private var generation = 0
    val url: String get() = Store.prefs.getString(URL, "").orEmpty()
    val label: String get() = Store.prefs.getString(LABEL, "").orEmpty().ifBlank { "My TV" }
    private fun file(url: String): File {
        val hash = MessageDigest.getInstance("SHA-256").digest(url.toByteArray()).joinToString("") { "%02x".format(it.toInt() and 255) }
        return File(Store.appContext.filesDir, "custom-playlist-$hash")
    }
    private fun read(): Pair<List<Channel>, List<String>> {
        val current = url
        if (current != cachedUrl) {
            cachedUrl = current
            cached = if (current.isEmpty()) emptyList<Channel>() to emptyList() else
                runCatching { parse(file(current).readText(), current).first }.getOrNull() ?: (emptyList<Channel>() to emptyList())
        }
        return cached
    }
    val channels get() = read().first
    val categories get() = read().second
    fun remove() {
        generation++
        val old = url
        Store.prefs.edit().remove(URL).remove(LABEL).apply()
        cachedUrl = ""; cached = emptyList<Channel>() to emptyList()
        if (old.isNotEmpty()) worker.execute { file(old).delete() }
    }
    fun cancelPending() { generation++ }
    fun load(link: String, tabLabel: String, done: (String?) -> Unit) {
        val serial = ++generation
        worker.execute {
            val result = runCatching {
                val uri = URI(link)
                require(uri.scheme in listOf("http", "https") && !uri.host.isNullOrBlank() && uri.userInfo == null) { "Enter a valid HTTP or HTTPS URL" }
                val text = Api.text(link)
                val result = parse(text, link)
                val parsed = result.first ?: error(result.second ?: "No playable channels")
                val target = file(link)
                val temporary = File(target.parentFile, target.name + ".tmp")
                temporary.writeText(text)
                check(temporary.renameTo(target)) { "Could not save playlist" }
                parsed
            }
            main.post {
                if (serial != generation) return@post
                result.fold({ parsed ->
                    cachedUrl = link; cached = parsed
                    Store.prefs.edit().putString(URL, link).putString(LABEL, tabLabel.trim().take(30)).apply()
                    done(null)
                }, { done(it.message ?: "Could not load playlist") })
            }
        }
    }

    private fun namespace(result: Pair<Pair<List<Channel>, List<String>>?, String?>, url: String): Pair<Pair<List<Channel>, List<String>>?, String?> {
        val data = result.first ?: return result
        val channels = data.first.map { channel ->
            val hash = MessageDigest.getInstance("SHA-256").digest((url + "\u0000" + channel.id).toByteArray())
            val value = java.nio.ByteBuffer.wrap(hash).long and Long.MAX_VALUE
            channel.copy(id = -1L - value.coerceAtMost(Long.MAX_VALUE - 1))
        }
        return (channels to data.second) to null
    }
    /** JSON supports an array or {channels:[...]}; each item has name and url/stream fields. */
    internal fun parse(text: String, base: String): Pair<Pair<List<Channel>, List<String>>?, String?> {
        val trimmed = text.trimStart('\uFEFF', ' ', '\n', '\r', '\t')
        if (trimmed.startsWith("#EXTM3U")) {
            if (trimmed.lineSequence().any { it.startsWith("#EXT-X-TARGETDURATION") || it.startsWith("#EXT-X-STREAM-INF") })
                return null to "This is a video stream, not a channel playlist"
            val resolved = trimmed.lineSequence().joinToString("\n") { line ->
                val part = line.trim()
                if (part.isEmpty() || part.startsWith("#")) line else runCatching {
                    URI(base).resolve(part).toString()
                }.getOrDefault(line)
            }
            return namespace(Free.parse(resolved), base)
        }
        return try {
            val array = if (trimmed.startsWith("[")) JSONArray(trimmed) else JSONObject(trimmed).getJSONArray("channels")
            val m3u = StringBuilder("#EXTM3U\n")
            for (i in 0 until array.length()) {
                val item = array.optJSONObject(i) ?: continue
                fun value(vararg keys: String): String = keys.asSequence().map { item.optString(it, "").trim() }.firstOrNull { it.isNotEmpty() && it != "null" }.orEmpty()
                fun safe(s: String) = s.replace('"', '\'').replace('\n', ' ').replace('\r', ' ')
                val name = safe(value("name", "title")); val raw = value("url", "stream", "stream_url")
                if (name.isBlank() || raw.isBlank()) continue
                val link = runCatching { URI(base).resolve(raw) }.getOrNull() ?: continue
                if (link.scheme !in listOf("http", "https") || link.host.isNullOrBlank()) continue
                val group = safe(value("group", "category").ifBlank { "General" })
                val logo = safe(value("logo", "image")); val id = safe(value("tvg-id", "id"))
                m3u.append("#EXTINF:-1 tvg-id=\"").append(id).append("\" tvg-logo=\"").append(logo)
                    .append("\" group-title=\"").append(group).append("\",").append(name).append('\n').append(link).append('\n')
            }
            namespace(Free.parse(m3u.toString()), base)
        } catch (_: Exception) { null to "Expected an M3U playlist or JSON channels array" }
    }
}
