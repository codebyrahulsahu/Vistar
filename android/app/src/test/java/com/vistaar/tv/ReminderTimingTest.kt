package com.vistaar.tv

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ReminderTimingTest {
    @Test fun fiveMinutesBeforeStart() { assertEquals(1_000_000L, reminderFireAt(1_300_000L, 999_999L)) }
    @Test fun alreadyDueAndInvalidAreRejected() {
        assertNull(reminderFireAt(1_300_000L, 1_000_000L))
        assertNull(reminderFireAt(300_000L, 0L))
    }
    @Test fun supportsStartAndTenMinuteOffsets() {
        assertEquals(1_300_000L, reminderFireAt(1_300_000L, 0L, 0L))
        assertEquals(700_000L, reminderFireAt(1_300_000L, 0L, 600_000L))
        assertNull(reminderFireAt(1_300_000L, 700_000L, 600_000L))
        assertNull(reminderFireAt(1_300_000L, 0L, -1L))
        assertNull(reminderFireAt(1_300_000L, 0L, 1_000L))
    }
    @Test fun identityDeduplicatesOnlySameChannelAndStart() {
        assertEquals(reminderKey(5, 1234), reminderKey(5, 1234))
        assertNotEquals(reminderKey(5, 1234), reminderKey(6, 1234))
        assertNotEquals(reminderKey(5, 1234), reminderKey(5, 1235))
    }
}
