package com.vistaar.tv

import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.MimeTypes
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.dash.DashMediaSource
import androidx.media3.exoplayer.dash.DefaultDashChunkSource
import androidx.media3.exoplayer.dash.manifest.DashManifestParser
import androidx.media3.exoplayer.hls.HlsDataSourceFactory
import androidx.media3.common.util.UriUtil
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import androidx.media3.exoplayer.drm.DefaultDrmSessionManager
import androidx.media3.exoplayer.drm.FrameworkMediaDrm
import androidx.media3.exoplayer.drm.HttpMediaDrmCallback
import androidx.media3.exoplayer.hls.HlsMediaSource
import androidx.media3.exoplayer.source.MediaSource

/** How a channel's stream is looked up and played; shared by the full player and the Live/Free TV preview so the rules stay in one place. */
object Streams {
    /** Stream URL + guide for a channel, resolved ahead of time. */
    class Resolved(val cur: Program?, val nxt: Program?, val play: Play, val at: Long)

    /** Looks up the guide and stream URL for [ch]. Blocking: call off the main thread. */
    fun resolve(ch: Channel): Resolved {
        if (ch.url.isNotEmpty()) return Resolved(null, null, Play(ch.url, ch.url.substringBefore('?').endsWith(".mpd"), ""), System.currentTimeMillis())
        val epg = Api.epg(ch.id)
        val t = System.currentTimeMillis()
        val cur = epg.firstOrNull { t in it.start..it.end }
        val nxt = cur?.let { c -> epg.firstOrNull { it.start >= c.end } }
        return Resolved(cur, nxt, Api.streamUrl(ch, cur), System.currentTimeMillis())
    }

    /** Catch-up playback of a specific past programme, bypassing the live now-playing lookup. */
    fun resolveCatchup(ch: Channel, p: Program): Resolved = Resolved(p, null, Api.catchupUrl(ch, p), System.currentTimeMillis())

    /**
     * Free (third-party) streams get their own user agent and referrer and never see Jio tokens; Jio streams get the
     * app's headers. [forceL3] is for the muted preview panel only: a hardware (L1) Widevine session needs a secure
     * output surface, which the preview's plain TextureView can't provide -- confirmed live (ERROR_CODE_DECODER_INIT_FAILED
     * on Jio channels only) -- so the preview asks for software (L3) decryption instead, which has no such requirement.
     */
    fun source(ch: Channel, play: Play, srno: Long, forceL3: Boolean = false, persistLive: Boolean = false): MediaSource {
        // The CDN hands out its auth cookie on the master playlist; variants/segments need it replayed.
        if (java.net.CookieHandler.getDefault() == null) java.net.CookieHandler.setDefault(java.net.CookieManager())
        val free = ch.url.isNotEmpty()
        val headers = if (free) (if (ch.ref.isEmpty()) emptyMap<String, String>() else mapOf("Referer" to ch.ref)) else Api.authHeaders(ch.id, srno)
        val ds = DefaultHttpDataSource.Factory()
            .setUserAgent(if (!free) Api.UA else ch.ua.ifEmpty { "Mozilla/5.0 (Linux; Android 11) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0 Safari/537.36" })
            .setAllowCrossProtocolRedirects(true).setDefaultRequestProperties(headers)
        val cacheLive = persistLive && !forceL3 && play.license.isEmpty()
        val scope = if (cacheLive) LiveDiskCache.scope(ch) else ""
        val run = UUID.randomUUID().toString()
        val dashIdentity = java.util.concurrent.atomic.AtomicReference<String?>()
        val dashChunks = if (!cacheLive) ds else LiveDiskCache.segments(ds, scope) { spec -> dashIdentity.get()?.let { "dash:$it:${spec.uri}" } }
        val segmentKeys = ConcurrentHashMap<String, String>()
        val hlsManifests = if (cacheLive && free) LivePlaylistSnapshots.factory(ds, scope) else ds
        val hlsSegments = if (!cacheLive) ds else LiveDiskCache.segments(ds, scope) { spec -> segmentKeys["${spec.uri}:${spec.position}"] }
        return if (play.dash) DashMediaSource.Factory(DefaultDashChunkSource.Factory(dashChunks), ds).apply {
            if (cacheLive) setManifestParser { uri, input ->
                DashManifestParser().parse(uri, input).also { manifest ->
                    val encrypted = (0 until manifest.periodCount).any { i -> manifest.getPeriod(i).adaptationSets.any { a -> a.representations.any { it.format.drmInitData != null } } }
                    dashIdentity.set(if (!manifest.dynamic || encrypted) null else manifest.availabilityStartTimeMs.takeIf { it != C.TIME_UNSET }?.toString() ?: run)
                }
            }
            if (play.license.isNotEmpty() && forceL3) setDrmSessionManagerProvider {
                DefaultDrmSessionManager.Builder().setMultiSession(true)
                    .setUuidAndExoMediaDrmProvider(C.WIDEVINE_UUID) { uuid ->
                        FrameworkMediaDrm.newInstance(uuid).apply { setPropertyString("securityLevel", "L3") }
                    }
                    .build(HttpMediaDrmCallback(play.license, DefaultHttpDataSource.Factory().setDefaultRequestProperties(headers)))
            }
        }.createMediaSource(
            MediaItem.Builder().setUri(play.url).setMimeType(MimeTypes.APPLICATION_MPD)
                .setMediaMetadata(MediaMetadata.Builder().setTitle(Catalog.label(ch)).setArtist("Vistaar Live TV").build())
                .apply {
                    if (play.license.isNotEmpty()) setDrmConfiguration(MediaItem.DrmConfiguration.Builder(C.WIDEVINE_UUID)
                        .setLicenseUri(play.license).setMultiSession(true).setLicenseRequestHeaders(headers).build())
                }.build())
        else HlsMediaSource.Factory(HlsDataSourceFactory { type ->
            (when (type) { C.DATA_TYPE_MEDIA -> hlsSegments; C.DATA_TYPE_MANIFEST -> hlsManifests; else -> ds }).createDataSource()
        }).setPlaylistParserFactory(NoIFramePlaylistParserFactory { playlist ->
            if (cacheLive && !playlist.hasEndTag) {
                playlist.segments.forEachIndexed { i, segment ->
                    val uri = UriUtil.resolve(playlist.baseUri, segment.url)
                    val key = "$uri:${segment.byteRangeOffset}"
                    if (segment.drmInitData == null && segment.fullSegmentEncryptionKeyUri == null) {
                        val timestamp = if (playlist.hasProgramDateTime) playlist.startTimeUs + segment.relativeStartTimeUs else null
                        val generation = timestamp?.toString() ?: "$run:${playlist.mediaSequence + i}"
                        segmentKeys[key] = "hls:$generation:${playlist.discontinuitySequence + segment.relativeDiscontinuitySequence}:$key"
                    } else segmentKeys.remove(key)
                }
                // Keep only a bounded index in RAM; the segment bytes themselves remain on disk.
                if (segmentKeys.size > 8192) segmentKeys.keys.take(segmentKeys.size - 4096).forEach { segmentKeys.remove(it) }
            }
        })
            .setAllowChunklessPreparation(true) // skip fetching a media playlist just to learn the track list
            .createMediaSource(MediaItem.Builder().setUri(play.url)
                .setMediaMetadata(MediaMetadata.Builder().setTitle(Catalog.label(ch)).setArtist("Vistaar Live TV").build())
                .build())
    }
}
