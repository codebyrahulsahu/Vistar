package com.vistaar.tv

import android.net.Uri
import androidx.media3.datasource.ByteArrayDataSource
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.HttpDataSource
import androidx.media3.datasource.TransferListener
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.security.MessageDigest

/** Small, short-lived metadata snapshots for clear public HLS. Network is always tried first. */
internal object LivePlaylistSnapshots {
    private const val MAX_PLAYLIST = 192 * 1024
    private const val MAX_METADATA = 4 * 1024 * 1024
    private const val MAX_AGE_MS = 30 * 60 * 1000L

    fun factory(upstream: DataSource.Factory, scope: String): DataSource.Factory = DataSource.Factory {
        object : DataSource {
            private val listeners = ArrayList<TransferListener>()
            private var current: DataSource? = null
            private var snapshot: File? = null
            private var buffer: ByteArrayOutputStream? = null
            override fun addTransferListener(listener: TransferListener) { listeners.add(listener); current?.addTransferListener(listener) }
            override fun open(spec: DataSpec): Long {
                val snapshotFile = runCatching { file(scope, spec.uri) }.getOrNull()
                val first = upstream.createDataSource()
                listeners.forEach { first.addTransferListener(it) }
                current = first
                return try {
                    first.open(spec).also {
                        // Do not snapshot redirected playlists or low-latency delta requests.
                        if (first.uri == spec.uri && spec.position == 0L && spec.uri.queryParameterNames.none { it.startsWith("_HLS_") }) {
                            snapshot = snapshotFile; buffer = ByteArrayOutputStream()
                        }
                    }
                } catch (e: IOException) {
                    runCatching { first.close() }; current = null
                    // A server rejecting or retiring a resource is not an offline condition.
                    if (e is HttpDataSource.InvalidResponseCodeException) throw e
                    val stored = snapshotFile?.takeIf { System.currentTimeMillis() - it.lastModified() in 0..MAX_AGE_MS && it.length() in 1..MAX_PLAYLIST.toLong() } ?: throw e
                    val bytes = runCatching { stored.readBytes() }.getOrNull() ?: throw e
                    ByteArrayDataSource(bytes).also { current = it; listeners.forEach(it::addTransferListener) }.open(spec)
                }
            }
            override fun read(target: ByteArray, offset: Int, length: Int): Int = checkNotNull(current).read(target, offset, length).also { n ->
                buffer?.let { data ->
                    if (n > 0 && data.size() + n <= MAX_PLAYLIST) data.write(target, offset, n)
                    else if (n > 0) buffer = null
                    else if (n == -1) {
                        buffer = null
                        snapshot?.let { path -> runCatching { store(path, data.toByteArray()) } }
                    }
                }
            }
            override fun close() { val source = current; current = null; buffer = null; snapshot = null; source?.close() }
            override fun getUri(): Uri? = current?.uri
            override fun getResponseHeaders(): Map<String, List<String>> = current?.responseHeaders ?: emptyMap()
        }
    }

    private fun directory() = File(Store.appContext.filesDir, "live-playlists-v1")
    private fun scopeTag(scope: String) = digest(scope).take(24)
    private fun digest(text: String) = MessageDigest.getInstance("SHA-256").digest(text.toByteArray()).joinToString("") { "%02x".format(it) }
    private fun file(scope: String, uri: Uri) = File(directory(), "${scopeTag(scope)}-${digest(uri.toString())}.m3u8")
    @Synchronized fun invalidate(scope: String) { directory().listFiles()?.filter { it.name.startsWith("${scopeTag(scope)}-") }?.forEach { it.delete() } }
    @Synchronized private fun store(file: File, bytes: ByteArray) {
        val text = bytes.toString(Charsets.UTF_8)
        if (!text.startsWith("#EXTM3U") || "#EXT-X-KEY" in text || "#EXT-X-SESSION-KEY" in text) { file.delete(); return }
        if ("#EXT-X-STREAM-INF" !in text && ("#EXT-X-PROGRAM-DATE-TIME" !in text || "#EXT-X-ENDLIST" in text)) return
        file.parentFile?.mkdirs()
        val atomic = android.util.AtomicFile(file)
        val stream = atomic.startWrite()
        try { stream.write(bytes); atomic.finishWrite(stream) } catch (e: IOException) { atomic.failWrite(stream); throw e }
        val files = directory().listFiles()?.sortedBy { it.lastModified() }.orEmpty()
        var total = files.sumOf { it.length() }
        for (old in files) { if (total <= MAX_METADATA) break; val size = old.length(); if (old.delete()) total -= size }
    }
}
