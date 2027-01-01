package com.sluggyard.tv.core.watchstate

import com.sluggyard.tv.core.debrid.bestDebridEpisodeMatch
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class AnimeContentIdTest {
    @Test
    fun `anime catalogs without seasons keep their show id`() {
        assertEquals("kitsu:12345", seriesContentId("kitsu:12345:7"))
        assertEquals("mal:63375", seriesContentId("mal:63375:7"))
        assertEquals("kitsu:12345", seriesContentId("kitsu:12345:1:7"))
        assertEquals("tt1", seriesContentId("tt1:2:9"))
        assertNull(parseSeasonEpisodeFromVideoId("kitsu:12345:7"))
    }

    @Test
    fun `next up asks anime catalogs for the episode`() {
        assertEquals("kitsu:45823:13", episodeStreamId("kitsu:45823", 1, 13))
        assertEquals("kitsu:45823:13", episodeStreamId("kitsu:45823:13", 1, 13))
    }

    @Test
    fun `a number in an episode title is not the episode number`() {
        val files = listOf("Show - 001 - Pilot.mkv", "Show - 002 - 04 Days Left.mkv", "Show - 004 - Real Title.mkv")
        assertEquals(files[2], files.bestDebridEpisodeMatch(1, 4) { it })
        val short = listOf("Show - 02 - 04 Days Left.mkv", "Show - 04 - Real Title.mkv")
        assertEquals(short[1], short.bestDebridEpisodeMatch(1, 4) { it })
    }
}
