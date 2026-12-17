package com.vistaar.tv

import org.json.JSONArray
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar

class ScheduleEpgTest {
    private val channel = ScheduleChannel(42, "epg-42", "news", 7, "News HD")
    private val day = Calendar.getInstance().apply { set(2026, 0, 1, 0, 0, 0); set(Calendar.MILLISECOND, 0) }.timeInMillis

    @Test fun scopedAndMatchingRowsAreOrderedAndOtherIdsExcluded() {
        val rows = JSONArray("""[{"channel_id":"43","showname":"Wrong","startEpoch":1767254400,"endEpoch":1767258000},
          {"channel_id":"epg-42","showname":"Later","start":"12:00","end":"13:00"},
          {"channel_name":"news","showname":"Earlier","start":"09:00","end":"10:00"},
          {"channel_number":9,"showname":"Wrong number","start":"08:00","end":"09:00"}]""")
        assertEquals(listOf("Earlier", "Later"), parseScheduleResponse(rows, channel, day).map { it.title })
    }
    @Test fun timestampsAndOvernightClockSlots() {
        assertEquals(1_700_000_000_000L, scheduleTime("1700000000", day))
        assertEquals(1_700_000_000_000L, scheduleTime("1700000000000", day))
        assertEquals(1_704_067_200_000L, scheduleTime("2024-01-01T00:00:00Z", day))
        val p = parseScheduleResponse(JSONArray("""[{"showname":"Night","start":"23:30","end":"00:30"}]"""), channel, day).single()
        assertTrue(p.end > p.start)
    }
}
