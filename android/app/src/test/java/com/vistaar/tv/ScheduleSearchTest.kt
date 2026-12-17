package com.vistaar.tv

import org.junit.Assert.assertEquals
import org.junit.Test

class ScheduleSearchTest {
    private val news = Channel(1, "News Network", 1, 6, false, "")
    private val movies = Channel(2, "Movies", 2, 6, false, "")
    private fun hit(channel: Channel, title: String, start: Long) =
        ScheduleHit(channel, Program(0, title, "", start, start + 50))

    @Test fun matchesTitlesOnlyAcrossChannelsAndSortsByTime() {
        val local = listOf(hit(news, "Morning Movie", 200), hit(movies, "News Hour", 100))
        val remote = listOf(hit(movies, "Movie Night", 50), hit(news, "Weather", 10))
        assertEquals(listOf("Movie Night", "Morning Movie"), mergeScheduleHits("mOvIe", local, remote).map { it.show.title })
        assertEquals(listOf("News Hour"), mergeScheduleHits("news", local, remote).map { it.show.title })
    }

    @Test fun deduplicatesTheSameSlotAndPrefersJio() {
        val local = hit(news, "Football", 100)
        val jio = hit(news, "Football Live", 100)
        assertEquals(listOf(jio), mergeScheduleHits("football", listOf(local), listOf(jio)))
    }
}
