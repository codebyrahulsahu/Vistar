package com.vistaar.tv

import android.net.Uri
import androidx.media3.common.C
import androidx.media3.database.StandaloneDatabaseProvider
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.TransferListener
import androidx.media3.datasource.cache.Cache
import androidx.media3.datasource.cache.CacheDataSource
import androidx.media3.datasource.cache.CacheEvictor
import androidx.media3.datasource.cache.CacheSpan
import androidx.media3.datasource.cache.SimpleCache
import java.io.File
import java.security.MessageDigest
import java.util.TreeSet
import java.util.UUID
import java.util.concurrent.Executors

/** One bounded disk cache shared by live playback. Manifests, keys and DRM licenses never enter it. */
internal object LiveDiskCache {
    val limits = listOf(100, 250, 500, 1024)
    private val prefs get() = Store.appContext.getSharedPreferences("live_disk_v1", 0)
    val limitMb get() = prefs.getInt("limit", 250)
    fun limitLabel(mb: Int) = if (mb == 1024) "1 GB" else "$mb MB"
    private val worker = Executors.newSingleThreadExecutor()
    private val evictor by lazy { AdjustableLru(limitMb.toLong() * 1024 * 1024) }
    private val cache by lazy { SimpleCache(File(Store.appContext.filesDir, "live-segments-v1"), evictor, StandaloneDatabaseProvider(Store.appContext)) }

    fun setLimit(mb: Int) {
        if (mb !in limits) return
        prefs.edit().putInt("limit", mb).apply()
        worker.execute { runCatching { evictor.update(cache, mb.toLong() * 1024 * 1024) } }
    }

    fun scope(ch: Channel): String = "${ch.id}:${prefs.getString("generation:${ch.id}", "0")}:${hash(ch.url)}:"
    fun refresh(ch: Channel) {
        val old = scope(ch)
        prefs.edit().putString("generation:${ch.id}", UUID.randomUUID().toString()).remove("resume:${ch.id}").apply()
        worker.execute { runCatching { cache.keys.filter { it.startsWith(old) }.forEach { cache.removeResource(it) }; LivePlaylistSnapshots.invalidate(old) } }
    }

    fun savePosition(ch: Channel, absoluteMs: Long) {
        if (absoluteMs > 0) prefs.edit().putLong("resume:${ch.id}", absoluteMs).apply()
    }
    fun position(ch: Channel): Long = prefs.getLong("resume:${ch.id}", C.TIME_UNSET)

    private fun hash(value: String): String = MessageDigest.getInstance("SHA-256").digest(value.toByteArray()).joinToString("") { "%02x".format(it) }

    /** A whitelist provided by the current manifest decides which resources represent cacheable segments. */
    fun segments(upstream: DataSource.Factory, scope: String, identity: (DataSpec) -> String?): DataSource.Factory = DataSource.Factory {
        object : DataSource {
            private val listeners = ArrayList<TransferListener>()
            private var current: DataSource? = null
            override fun addTransferListener(listener: TransferListener) { listeners.add(listener); current?.addTransferListener(listener) }
            override fun open(spec: DataSpec): Long {
                val id = identity(spec)
                val source = if (id != null) runCatching {
                    CacheDataSource.Factory().setCache(cache).setUpstreamDataSourceFactory(upstream)
                        .setFlags(CacheDataSource.FLAG_IGNORE_CACHE_ON_ERROR or CacheDataSource.FLAG_BLOCK_ON_CACHE)
                        .setCacheKeyFactory { scope + hash(id) }.createDataSource()
                }.getOrElse { upstream.createDataSource() } else upstream.createDataSource()
                current = source
                listeners.forEach { source.addTransferListener(it) }
                return source.open(spec)
            }
            override fun read(buffer: ByteArray, offset: Int, length: Int): Int = checkNotNull(current).read(buffer, offset, length)
            override fun getUri(): Uri? = current?.uri
            override fun getResponseHeaders(): Map<String, List<String>> = current?.responseHeaders ?: emptyMap()
            override fun close() { val source = current; current = null; source?.close() }
        }
    }

    private class AdjustableLru(@Volatile private var limit: Long) : CacheEvictor {
        private val spans = TreeSet(compareBy<CacheSpan>({ it.lastTouchTimestamp }, { it.key }, { it.position }))
        private var bytes = 0L
        fun update(cache: SimpleCache, newLimit: Long) { synchronized(cache) { limit = newLimit; evict(cache, 0) } }
        override fun requiresCacheSpanTouches() = true
        override fun onCacheInitialized() = Unit
        override fun onStartFile(cache: Cache, key: String, position: Long, length: Long) = evict(cache, length.coerceAtLeast(0))
        override fun onSpanAdded(cache: Cache, span: CacheSpan) { if (spans.add(span)) bytes += span.length; evict(cache, 0) }
        override fun onSpanRemoved(cache: Cache, span: CacheSpan) { if (spans.remove(span)) bytes -= span.length }
        override fun onSpanTouched(cache: Cache, old: CacheSpan, new: CacheSpan) { onSpanRemoved(cache, old); onSpanAdded(cache, new) }
        private fun evict(cache: Cache, reserve: Long) {
            while (spans.isNotEmpty() && bytes + reserve > limit) {
                val oldest = spans.first()
                cache.removeSpan(oldest)
                if (spans.contains(oldest)) break
            }
        }
    }
}

/** Map a saved wall-clock time onto the newly loaded DVR window, not onto an unrelated sliding offset. */
internal fun liveResumeOffset(saved: Long, windowStart: Long, duration: Long): Long? {
    if (saved <= 0 || windowStart <= 0 || duration <= 0 || saved >= windowStart + duration) return null
    return (saved - windowStart).coerceAtLeast(0)
}
