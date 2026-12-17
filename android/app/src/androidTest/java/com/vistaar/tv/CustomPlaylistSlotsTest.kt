package com.vistaar.tv

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class CustomPlaylistSlotsTest {
    @Test fun eachSlotHasAnIndependentPersistedUrlAndTarget() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        Store.init(context)
        val prefs = Store.prefs
        val keys = (0 until CustomPlaylist.SLOT_COUNT).map { if (it == 0) "customPlaylistUrl" else "customPlaylistUrl.$it" }
        val old = keys.associateWith { prefs.getString(it, null) }
        try {
            val edit = prefs.edit()
            keys.forEachIndexed { index, key -> edit.putString(key, "https://example.org/$index.m3u") }
            edit.commit()
            keys.indices.forEach { assertEquals("https://example.org/$it.m3u", CustomPlaylist.url(it)) }
            assertEquals(5, keys.indices.map { customTvTarget(it) }.distinct().size)
        } finally {
            val edit = prefs.edit()
            old.forEach { (key, value) -> if (value == null) edit.remove(key) else edit.putString(key, value) }
            edit.commit()
        }
    }
}
