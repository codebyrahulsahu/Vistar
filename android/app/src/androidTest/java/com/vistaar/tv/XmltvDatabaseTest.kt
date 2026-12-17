package com.vistaar.tv

import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class XmltvDatabaseTest {
    private lateinit var database: XmltvDatabase
    @Before fun setup() {
        database = Room.inMemoryDatabaseBuilder(InstrumentationRegistry.getInstrumentation().targetContext, XmltvDatabase::class.java)
            .allowMainThreadQueries().build()
    }
    @After fun close() = database.close()

    @Test fun successfulCommitDropsExpiredAndFailedBatchPreservesSchedule() = runBlocking {
        val dao = database.programmes()
        dao.stage(listOf(XmltvStaged("a", 1, 0, 100, "expired", ""), XmltvStaged("a", 1, 100, 200, "now", ""),
            XmltvStaged("a", 1, 210, 300, "next", "")))
        assertTrue(dao.commitBatch("a", 100))
        assertEquals(listOf("now", "next"), dao.observe(1).first().map { it.title })
        dao.stage(listOf(XmltvStaged("b", 1, 0, 50, "old", "")))
        assertFalse(dao.commitBatch("b", 100))
        assertEquals(listOf("now", "next"), dao.observe(1).first().map { it.title })
    }
}
