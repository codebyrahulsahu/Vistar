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
    const val SLOT_COUNT = 5
    private const val URL = "customPlaylistUrl"
    private const val LABEL = "customPlaylistLabel"
    private val worker = Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())
    private val cachedUrls = Array(SLOT_COUNT) { "" }
    private val cached = Array(SLOT_COUNT) { emptyList<Channel>() to emptyList<String>() }
    private val generations = java.util.concurrent.atomic.AtomicIntegerArray(SLOT_COUNT)
    private fun key(base: String, slot: Int): String {
        require(slot in 0 until SLOT_COUNT)
        return if (slot == 0) base else "$base.$slot"
    }
    fun isPreferenceKey(key: String?) = key?.startsWith(URL) == true || key?.startsWith(LABEL) == true
    fun url(slot: Int): String = Store.prefs.getString(key(URL, slot), "").orEmpty()
    fun label(slot: Int): String = Store.prefs.getString(key(LABEL, slot), "").orEmpty().ifBlank { if (slot == 0) "My TV" else "My TV ${slot + 1}" }
    val url get() = url(0)
    val label get() = label(0)
    private fun file(url: String): File {
        val hash = MessageDigest.getInstance("SHA-256").digest(url.toByteArray()).joinToString("") { "%02x".format(it.toInt() and 255) }
        return File(Store.appContext.filesDir, "custom-playlist-$hash")
    }
    private fun read(slot: Int): Pair<List<Channel>, List<String>> {
        val current = url(slot)
        if (current != cachedUrls[slot]) {
            cachedUrls[slot] = current
            cached[slot] = if (current.isEmpty()) emptyList<Channel>() to emptyList() else
                runCatching { parse(file(current).readText(), current).first }.getOrNull() ?: (emptyList<Channel>() to emptyList())
        }
        return cached[slot]
    }
    fun channels(slot: Int) = read(slot).first
    fun categories(slot: Int) = read(slot).second
    val channels get() = (0 until SLOT_COUNT).flatMap { channels(it) }.distinctBy { it.id }
    fun remove(slot: Int) {
        cancelPending(slot)
        val old = url(slot)
        Store.prefs.edit().remove(key(URL, slot)).remove(key(LABEL, slot)).apply()
        cachedUrls[slot] = ""; cached[slot] = emptyList<Channel>() to emptyList()
        if (old.isNotEmpty()) worker.execute {
            if ((0 until SLOT_COUNT).none { url(it) == old }) file(old).delete()
        }
    }
    fun cancelPending(slot: Int) { generations.incrementAndGet(slot) }
    fun load(slot: Int, link: String, tabLabel: String, done: (String?) -> Unit) {
        val serial = generations.incrementAndGet(slot)
        worker.execute {
            val result = runCatching {
                val uri = URI(link)
                require(uri.scheme in listOf("http", "https") && !uri.host.isNullOrBlank() && uri.userInfo == null) { "Enter a valid HTTP or HTTPS URL" }
                val text = Api.text(link)
                val result = parse(text, link)
                val parsed = result.first ?: error(result.second ?: "No playable channels")
                if (generations.get(slot) != serial) return@execute
                val target = file(link)
                val temporary = File(target.parentFile, target.name + ".tmp")
                temporary.writeText(text)
                check(temporary.renameTo(target)) { "Could not save playlist" }
                parsed
            }
            main.post {
                if (serial != generations.get(slot)) return@post
                result.fold({ parsed ->
                    (0 until SLOT_COUNT).filter { it != slot && cachedUrls[it] == link }.forEach { cached[it] = parsed }
                    cachedUrls[slot] = link; cached[slot] = parsed
                    Store.prefs.edit().putString(key(URL, slot), link).putString(key(LABEL, slot), tabLabel.trim().take(30)).apply()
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
