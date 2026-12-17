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
        Log.d("EPG_DEBUG", "Scheduling XMLTV periodic (12h) and initial (2s) work")
        manager.enqueueUniquePeriodicWork("xmltv-periodic", ExistingPeriodicWorkPolicy.KEEP,
            PeriodicWorkRequestBuilder<EpgSyncWorker>(12, TimeUnit.HOURS).setConstraints(constraints).setInitialDelay(12, TimeUnit.HOURS).build())
        enqueueInitial(context)
    }
    /** User-requested refresh uses the same transactional XMLTV pipeline as scheduled sync. */
    fun download(context: Context): UUID {
        val request = OneTimeWorkRequestBuilder<EpgSyncWorker>().setConstraints(constraints).build()
        WorkManager.getInstance(context).enqueueUniqueWork("xmltv-user-download", ExistingWorkPolicy.REPLACE, request)
        return request.id
    }
    fun enqueueInitial(context: Context, replace: Boolean = false) {
        Log.d("EPG_DEBUG", "Enqueue XMLTV initial work replace=$replace")
        WorkManager.getInstance(context).enqueueUniqueWork("xmltv-initial", if (replace) ExistingWorkPolicy.REPLACE else ExistingWorkPolicy.KEEP,
            OneTimeWorkRequestBuilder<EpgSyncWorker>().setConstraints(constraints).setInitialDelay(2, TimeUnit.SECONDS).build())
    }
}

class EpgSyncWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        serial.withLock {
            Log.d("EPG_DEBUG", "XMLTV worker started, attempt=$runAttemptCount")
            try { sync() } catch (e: kotlinx.coroutines.CancellationException) { throw e }
            catch (e: Exception) { Log.d("EPG_DEBUG", "XMLTV worker failed: ${e.javaClass.simpleName}"); Result.retry() }
        }
    }

    private suspend fun sync(): Result {
        val sourceUrl = Store.playlistUrl
        val playlist = Free.cachedPlaylist()
        val freeChannels = playlist?.let { Free.parse(it).first?.first }.orEmpty()
        val jioChannels = Catalog.loadSaved()
        val channels = xmltvCandidateChannels(freeChannels, jioChannels)
        Log.d("EPG_DEBUG", "XMLTV catalog: playlist=${freeChannels.size}, Jio=${jioChannels.size}, header=${playlist != null}")
        if (channels.isEmpty()) { Log.d("EPG_DEBUG", "No cached channels yet; retrying"); return Result.retry() }
        val urls = xmltvSourceOrder(playlist?.let(::xmltvHeaderUrls).orEmpty(), XmltvConfig.fallbacks(applicationContext))
        val dao = XmltvDatabase.get(applicationContext).programmes()
        dao.clearStaging()
        val http = OkHttpClient.Builder().connectTimeout(10, TimeUnit.SECONDS).readTimeout(20, TimeUnit.SECONDS).callTimeout(120, TimeUnit.SECONDS).build()
        for (url in urls) {
            currentCoroutineContext().ensureActive()
            if (isStopped) return Result.retry()
            val batch = UUID.randomUUID().toString()
            val safeUrl = url.substringBefore('?').substringBefore('#').replace(Regex("(://)[^/@]+@"), "$1")
            Log.d("EPG_DEBUG", "Fetching XMLTV source=$safeUrl")
            try {
                val context = currentCoroutineContext()
                val call = http.newCall(Request.Builder().url(url).header("Accept-Encoding", "identity").build())
                call.execute().use { response ->
                    Log.d("EPG_DEBUG", "XMLTV HTTP status=${response.code} source=$safeUrl")
                    if (!response.isSuccessful) throw IllegalStateException("HTTP error")
                    val body = response.body ?: throw IllegalStateException("Empty feed")
                    openXmltvStream(body.byteStream()).use { decoded ->
                        Log.d("EPG_DEBUG", "XMLTV stream gzipLayers=${decoded.gzipLayers} source=$safeUrl")
                        run {
                            val buffer = ArrayList<XmltvStaged>(256)
                            var stats = XmltvParseStats()
                            val count = parseXmltv(decoded.stream, channels, System.currentTimeMillis(), onStats = { stats = it }) { id, p ->
                                context.ensureActive()
                                if (isStopped) throw kotlinx.coroutines.CancellationException("Stopped")
                                buffer.add(XmltvStaged(batch, id, p.start, p.end, p.title, p.desc))
                                if (buffer.size >= 256) { dao.stage(buffer.toList()); buffer.clear() }
                            }
                            if (buffer.isNotEmpty()) dao.stage(buffer)
                            Log.d("EPG_DEBUG", "XMLTV source=$safeUrl channels=${stats.channels} matchedChannels=${stats.matchedChannels} programmesParsed=${stats.programmes} programmesMatched=${stats.matchedProgrammes} stored=$count")
                            context.ensureActive()
                            if (count == 0 || isStopped || Store.playlistUrl != sourceUrl || !dao.commitBatch(batch, System.currentTimeMillis())) throw IllegalStateException("No matching programmes")
                        }
                    }
                }
                Log.d("EPG_DEBUG", "XMLTV sync committed source=$safeUrl")
                return Result.success()
            } catch (e: kotlinx.coroutines.CancellationException) { dao.clearBatch(batch); throw e }
            catch (e: Exception) { dao.clearBatch(batch); Log.d("EPG_DEBUG", "XMLTV source failed=$safeUrl error=${e.javaClass.simpleName}") }
        }
        return Result.retry()
    }
    private companion object { val serial = Mutex() }
}
