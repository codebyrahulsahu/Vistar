package com.vistaar.tv

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.LruCache
import okhttp3.Call
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import java.io.File
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/** Serial, best-effort snapshots. Never creates an ExoPlayer or decodes protected content. */
internal class BrowseSnapshots(context: Context, private var deliver: ((Long, Bitmap) -> Unit)?) {
    private val app = context.applicationContext
    private val dir = File(app.cacheDir, "browse-snapshots-v1").apply { mkdirs() }
    private val memory = object : LruCache<Long, Bitmap>(12 * 1024 * 1024) {
        override fun sizeOf(key: Long, value: Bitmap) = value.allocationByteCount
    }
    private val worker = Executors.newSingleThreadExecutor()
    private val diskReader = Executors.newSingleThreadExecutor()
    private val diskPending = mutableSetOf<Long>() // main thread only
    private val ui = Handler(Looper.getMainLooper())
    private val http = OkHttpClient.Builder().connectTimeout(4, TimeUnit.SECONDS).readTimeout(5, TimeUnit.SECONDS)
        .callTimeout(7, TimeUnit.SECONDS).followRedirects(false).followSslRedirects(false).build()
    private val lock = Any()
    @Volatile private var generation = 0
    private var call: Call? = null
    private var channels: List<Channel> = emptyList()
    private var active = false
    private var refresh = false
    private var initial = false
    @Volatile private var closed = false
    private val next = Runnable { runPass() }

    fun cached(id: Long): Bitmap? = memory.get(id)

    /** Read an existing disk snapshot without waiting for the network queue. */
    fun loadCached(id: Long) {
        if (closed || memory.get(id) != null || !diskPending.add(id)) return
        diskReader.execute {
            val bitmap = BitmapFactory.decodeFile(File(dir, "$id.jpg").path)
            ui.post {
                diskPending.remove(id)
                if (!closed && bitmap != null && memory.get(id) == null) {
                    memory.put(id, bitmap); deliver?.invoke(id, bitmap)
                }
            }
        }
    }

    /** Call on the main thread. A hidden feed may finish its first pass, but never refreshes. */
    fun start(list: List<Channel>, expanded: Boolean) {
        if (closed) return
        val changed = !active || channels.map { it.id } != list.map { it.id }
        if (changed) {
            cancelWork(); channels = list.toList(); active = true; refresh = expanded; initial = true
            ui.postDelayed(next, 1_000)
        } else {
            val wasRefreshing = refresh
            refresh = expanded
            if (!expanded && !initial && wasRefreshing) cancelWork()
            else if (expanded && !wasRefreshing && !initial) { ui.removeCallbacks(next); ui.post(next) }
        }
    }

    fun pause() { active = false; refresh = false; initial = false; cancelWork() }

    private fun cancelWork() {
        generation++
        ui.removeCallbacks(next)
        synchronized(lock) { call?.cancel(); call = null }
    }

    private fun runPass() {
        if (!active || closed || (!initial && !refresh)) return
        val token = generation
        val list = channels
        val started = SystemClock.elapsedRealtime()
        worker.execute {
            for (ch in list) {
                if (token != generation || Thread.currentThread().isInterrupted) break
                val file = File(dir, "${ch.id}.jpg")
                if (memory.get(ch.id) == null && file.isFile) {
                    val bitmap = BitmapFactory.decodeFile(file.path)
                    if (bitmap != null && token == generation) publish(ch.id, bitmap, token)
                }
                if (file.isFile && System.currentTimeMillis() - file.lastModified() in 0 until INTERVAL) continue
                try { Thread.sleep(250) } catch (_: InterruptedException) { break }
                val bitmap = try { extract(ch, token) } catch (_: Exception) { null } ?: continue
                if (token != generation) break
                val tmp = File(dir, "${ch.id}.tmp")
                try {
                    tmp.outputStream().use { bitmap.compress(Bitmap.CompressFormat.JPEG, 78, it) }
                    if (token == generation && tmp.renameTo(file)) {
                        file.setLastModified(System.currentTimeMillis()); trimDisk()
                        publish(ch.id, bitmap, token)
                    }
                } catch (_: Exception) { } finally { tmp.delete() }
            }
            ui.post {
                if (token != generation || !active || closed) return@post
                initial = false
                if (refresh) ui.postDelayed(next, (INTERVAL - (SystemClock.elapsedRealtime() - started)).coerceAtLeast(1000))
            }
        }
    }

    private fun publish(id: Long, bitmap: Bitmap, token: Int) {
        memory.put(id, bitmap)
        ui.post { if (token == generation && active && !closed) deliver?.invoke(id, bitmap) }
    }

    private fun trimDisk() {
        val files = dir.listFiles { f -> f.extension == "jpg" }?.sortedBy { it.lastModified() } ?: return
        var total = files.sumOf { it.length() }
        for (file in files) { if (total <= 40L * 1024 * 1024) break; total -= file.length(); file.delete() }
    }

    private fun download(url: String, headers: Map<String, String>, limit: Int, token: Int): ByteArray? {
        if (token != generation) return null
        val request = Request.Builder().url(url).apply { headers.forEach { (k, v) -> header(k, v) } }.build()
        val requestCall = http.newCall(request)
        synchronized(lock) { if (token != generation) return null; call = requestCall }
        try {
            requestCall.execute().use { response ->
                if (!response.isSuccessful) return null
                val body = response.body ?: return null
                if (body.contentLength() > limit) return null
                val source = body.source(); val buffer = okio.Buffer()
                while (buffer.size <= limit && token == generation) {
                    if (source.read(buffer, minOf(8192L, limit + 1L - buffer.size)) == -1L) break
                }
                if (buffer.size > limit || token != generation) return null
                return buffer.readByteArray()
            }
        } finally { synchronized(lock) { if (call === requestCall) call = null } }
    }

    private fun extract(ch: Channel, token: Int): Bitmap? {
        val resolved = Streams.resolve(ch)
        val play = resolved.play
        if (token != generation || play.dash || play.license.isNotEmpty()) return null
        val origin = play.url.toHttpUrlOrNull() ?: return null
        val headers = if (ch.url.isEmpty()) Api.authHeaders(ch.id, resolved.cur?.srno ?: 0) + ("User-Agent" to Api.UA)
            else mapOf("User-Agent" to ch.ua.ifEmpty { "Mozilla/5.0" }) + if (ch.ref.isNotEmpty()) mapOf("Referer" to ch.ref) else emptyMap()
        fun get(url: String, limit: Int): ByteArray? {
            val target = url.toHttpUrlOrNull() ?: return null
            // Do not forward channel credentials or referrers to another origin.
            val safe = if (origin.scheme == target.scheme && origin.host == target.host && origin.port == target.port) headers else emptyMap()
            return download(url, safe, limit, token)
        }
        var uri = origin
        var playlist = get(uri.toString(), 256 * 1024)?.toString(Charsets.UTF_8) ?: return null
        repeat(2) {
            val lines = playlist.lines().map { it.trim() }
            val variants = lines.indices.filter { lines[it].startsWith("#EXT-X-STREAM-INF:") }.mapNotNull { i ->
                val bitrate = Regex("(?:^|,)BANDWIDTH=(\\d+)").find(lines[i].substringAfter(':'))?.groupValues?.get(1)?.toLongOrNull() ?: Long.MAX_VALUE
                val path = lines.drop(i + 1).firstOrNull { it.isNotEmpty() && !it.startsWith('#') } ?: return@mapNotNull null
                uri.resolve(path)?.let { bitrate to it }
            }
            if (variants.isEmpty()) return@repeat
            uri = variants.minByOrNull { it.first }!!.second
            playlist = get(uri.toString(), 256 * 1024)?.toString(Charsets.UTF_8) ?: return null
        }
        val segment = snapshotSegment(playlist) ?: return null
        val segmentUrl = uri.resolve(segment) ?: return null
        val bytes = get(segmentUrl.toString(), 2 * 1024 * 1024) ?: return null
        if (token != generation) return null
        val temp = File.createTempFile("browse-segment-", ".ts", app.cacheDir)
        val retriever = MediaMetadataRetriever()
        try {
            temp.writeBytes(bytes)
            if (token != generation) return null
            retriever.setDataSource(temp.path)
            val frame = if (Build.VERSION.SDK_INT >= 27) retriever.getScaledFrameAtTime(-1, MediaMetadataRetriever.OPTION_CLOSEST_SYNC, 480, 270)
                else retriever.getFrameAtTime(-1, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
            frame ?: return null
            if (frame.width <= 480 && frame.height <= 270) return frame
            val scale = minOf(480f / frame.width, 270f / frame.height)
            return Bitmap.createScaledBitmap(frame, (frame.width * scale).toInt().coerceAtLeast(1), (frame.height * scale).toInt().coerceAtLeast(1), true).also { if (it !== frame) frame.recycle() }
        } finally { runCatching { retriever.release() }; temp.delete() }
    }

    fun close() { pause(); closed = true; deliver = null; worker.shutdownNow(); diskReader.shutdownNow(); ui.removeCallbacksAndMessages(null); diskPending.clear(); memory.evictAll() }
    private companion object { const val INTERVAL = 15_000L }
}
