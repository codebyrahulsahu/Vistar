package com.vistaar.tv

/** Only independent, clear media segments can safely be passed to the local frame extractor. */
internal fun snapshotSegment(playlist: String): String? {
    if (!playlist.trimStart().startsWith("#EXTM3U")) return null
    val lines = playlist.lines().map { it.trim() }
    if (lines.any { (it.startsWith("#EXT-X-KEY:") || it.startsWith("#EXT-X-SESSION-KEY:")) && !it.contains("METHOD=NONE") } ||
        lines.any { it.startsWith("#EXT-X-MAP:") || it.startsWith("#EXT-X-BYTERANGE:") || it.startsWith("#EXT-X-STREAM-INF:") }) return null
    return lines.lastOrNull { it.isNotEmpty() && !it.startsWith('#') }
}
