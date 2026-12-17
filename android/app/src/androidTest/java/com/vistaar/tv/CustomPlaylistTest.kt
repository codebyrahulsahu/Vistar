package com.vistaar.tv

import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class CustomPlaylistTest {
    private val base = "https://example.org/playlist/list.m3u"

    @Test fun parsesAndResolvesM3u() {
        val parsed = CustomPlaylist.parse("#EXTM3U\n#EXTINF:-1 group-title=\"News\",News HD\n../live.m3u8\n", base).first!!
        assertEquals("https://example.org/live.m3u8", parsed.first.single().url)
        assertEquals(listOf("News"), parsed.second)
        assertEquals(parsed.first.single().id, CustomPlaylist.parse("#EXTM3U\n#EXTINF:-1 group-title=\"News\",News HD\n../live.m3u8\n", base).first!!.first.single().id)
    }

    @Test fun jsonAndInvalidPlaylists() {
        val result = CustomPlaylist.parse("""{"channels":[{"name":"Example","stream":"https://example.org/live.m3u8","category":"News"}]}""", base)
        assertEquals("Example", result.first!!.first.single().name)
        assertNull(CustomPlaylist.parse("not a playlist", base).first)
        assertNull(CustomPlaylist.parse("#EXTM3U\n#EXT-X-TARGETDURATION:5\n#EXTINF:5,\nsegment.ts", base).first)
    }
}
