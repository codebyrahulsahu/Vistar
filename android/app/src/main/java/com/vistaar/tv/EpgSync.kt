package com.vistaar.tv

import android.content.Context
import android.util.Log
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import java.io.BufferedInputStream
import java.util.UUID
import java.util.concurrent.TimeUnit
import java.util.zip.GZIPInputStream

private val Context.epgSettings by preferencesDataStore(name = "xmltv_settings")

/** Local configuration; callers may replace the seeded fallbacks without a backend or account. */
internal object XmltvConfig {
    private val key = stringPreferencesKey("fallback_urls")
    private val defaults = listOf("https://www.open-epg.com/files/india.xml.gz", "https://GaneshT2305.github.io/india-epg/epg.xml.gz")
    suspend fun fallbacks(context: Context): List<String> {
        val data = context.epgSettings.data.first()
        val raw = data[key]
        if (raw == null) {
            context.epgSettings.edit { if (it[key] == null) it[key] = JSONArray(defaults).toString() }
            return defaults
        }
        return runCatching { val arr = JSONArray(raw); (0 until arr.length()).map { arr.getString(it) }.filter { it.startsWith("https://") || it.startsWith("http://") } }.getOrDefault(emptyList())
    }
    suspend fun setFallbacks(context: Context, urls: List<String>) {
        context.epgSettings.edit { it[key] = JSONArray(urls.filter { url -> url.startsWith("https://") || url.startsWith("http://") }).toString() }
    }
}

internal object EpgSync {
    private val constraints = Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()
    fun schedule(context: Context) {
        val manager = WorkManager.getInstance(context)
        manager.enqueueUniquePeriodicWork("xmltv-periodic", ExistingPeriodicWorkPolicy.KEEP,
            PeriodicWorkRequestBuilder<EpgSyncWorker>(12, TimeUnit.HOURS).setConstraints(constraints).setInitialDelay(12, TimeUnit.HOURS).build())
        enqueueInitial(context)
    }
    fun enqueueInitial(context: Context, replace: Boolean = false) {
        WorkManager.getInstance(context).enqueueUniqueWork("xmltv-initial", if (replace) ExistingWorkPolicy.REPLACE else ExistingWorkPolicy.KEEP,
            OneTimeWorkRequestBuilder<EpgSyncWorker>().setConstraints(constraints).setInitialDelay(2, TimeUnit.SECONDS).build())
    }
}

class EpgSyncWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        serial.withLock {
            try { sync() } catch (e: kotlinx.coroutines.CancellationException) { throw e }
            catch (_: Exception) { Log.d("XmltvSync", "Background schedule sync failed"); Result.retry() }
        }
    }

    private suspend fun sync(): Result {
        val sourceUrl = Store.playlistUrl
        val playlist = Free.cachedPlaylist() ?: return Result.retry()
        val channels = Free.parse(playlist).first?.first.orEmpty()
        if (channels.isEmpty()) return Result.retry()
        val urls = xmltvSourceOrder(xmltvHeaderUrls(playlist), XmltvConfig.fallbacks(applicationContext))
        val dao = XmltvDatabase.get(applicationContext).programmes()
        dao.clearStaging()
        val http = OkHttpClient.Builder().connectTimeout(10, TimeUnit.SECONDS).readTimeout(20, TimeUnit.SECONDS).callTimeout(45, TimeUnit.SECONDS).build()
        for (url in urls) {
            currentCoroutineContext().ensureActive()
            if (isStopped) return Result.retry()
            val batch = UUID.randomUUID().toString()
            try {
                val context = currentCoroutineContext()
                val call = http.newCall(Request.Builder().url(url).header("Accept-Encoding", "identity").build())
                call.execute().use { response ->
                    if (!response.isSuccessful) throw IllegalStateException("HTTP error")
                    val body = response.body ?: throw IllegalStateException("Empty feed")
                    BufferedInputStream(body.byteStream()).use { input ->
                        input.mark(2)
                        val gzip = input.read() == 0x1f && input.read() == 0x8b
                        input.reset()
                        val stream = if (gzip) GZIPInputStream(input) else input
                        stream.use {
                            val buffer = ArrayList<XmltvStaged>(256)
                            val count = parseXmltv(it, channels, System.currentTimeMillis()) { id, p ->
                                context.ensureActive()
                                if (isStopped) throw kotlinx.coroutines.CancellationException("Stopped")
                                buffer.add(XmltvStaged(batch, id, p.start, p.end, p.title, p.desc))
                                if (buffer.size >= 256) { dao.stage(buffer.toList()); buffer.clear() }
                            }
                            if (buffer.isNotEmpty()) dao.stage(buffer)
                            context.ensureActive()
                            if (count == 0 || isStopped || Store.playlistUrl != sourceUrl || !dao.commitBatch(batch, System.currentTimeMillis())) throw IllegalStateException("No matching programmes")
                        }
                    }
                }
                return Result.success()
            } catch (e: kotlinx.coroutines.CancellationException) { dao.clearBatch(batch); throw e }
            catch (_: Exception) { dao.clearBatch(batch); Log.d("XmltvSync", "Schedule source unavailable") }
        }
        return Result.retry()
    }
    private companion object { val serial = Mutex() }
}
