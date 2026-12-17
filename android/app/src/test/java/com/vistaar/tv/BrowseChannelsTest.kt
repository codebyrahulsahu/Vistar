package com.vistaar.tv

import org.junit.Assert.assertEquals
import org.junit.Test

class BrowseChannelsTest {
    private fun ch(id: Long, cat: Int = 0, lang: Int = 1, name: String = "c$id") =
        Channel(id, name, 0, lang, false, "", cat = cat)
    private val genres = mapOf(6 to "Movies", 13 to "Music")
    private val freeCategories = listOf("Movies", "Music", "Animation")

    @Test fun matchesCurrentCategoryAndUpdatesOnChange() {
        val movies = ch(1, 6, name = "DD Movies")
        val music = ch(2, 13, name = "DD Music")
        val channels = listOf(movies, music, ch(3, 6), ch(4, 13), ch(-1, lang = -1), ch(-2, lang = -2))
        assertEquals(listOf(3L, -1L), browseChannels(channels, movies, freeCategories, genres).map { it.id })
        assertEquals(listOf(4L, -2L), browseChannels(channels, music, freeCategories, genres).map { it.id })
        assertEquals(listOf(1L, 3L), browseChannels(channels, channels[4], freeCategories, genres).map { it.id })
    }

    @Test fun includesEveryMatchingChannelWithoutMixingCategories() {
        val current = ch(1, 6)
        val matches = (2L..45L).map { ch(it, 6) }
        val music = ch(50, 13)
        assertEquals(matches, browseChannels(listOf(current, music) + matches, current, freeCategories, genres))
    }

    @Test fun unknownAndDifferentCategoriesNeverFallBack() {
        val unknown = ch(1, 99)
        val channels = listOf(unknown, ch(2, 99), ch(-1, lang = -9), ch(-2, lang = -3), ch(3, 6))
        assertEquals(emptyList<Channel>(), browseChannels(channels, unknown, freeCategories, genres))
        assertEquals(emptyList<Channel>(), browseChannels(channels, channels[2], freeCategories, genres))
        assertEquals(emptyList<Channel>(), browseChannels(channels, channels[3], freeCategories, genres))
    }
}
