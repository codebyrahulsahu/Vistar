package com.vistaar.tv

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class HlsSnapshotPlaylistTest {
    @Test fun choosesMostRecentClearSegment() {
        assertEquals("two.ts?token=1", snapshotSegment("#EXTM3U\n#EXTINF:6,\none.ts\n#EXTINF:6,\ntwo.ts?token=1\n"))
    }
    @Test fun refusesEncryptedAndIncompleteSegments() {
        assertNull(snapshotSegment("#EXTM3U\n#EXT-X-KEY:METHOD=AES-128,URI=key\nsegment.ts"))
        assertNull(snapshotSegment("#EXTM3U\n#EXT-X-MAP:URI=init.mp4\nsegment.m4s"))
        assertNull(snapshotSegment("#EXTM3U\n#EXT-X-BYTERANGE:100@0\nsegment.ts"))
        assertNull(snapshotSegment("#EXTM3U\n#EXT-X-STREAM-INF:BANDWIDTH=100\nchild.m3u8"))
        assertNull(snapshotSegment("not a playlist"))
    }
}
