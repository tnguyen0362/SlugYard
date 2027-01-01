package com.sluggyard.tv.core.watchstate

import com.sluggyard.tv.domain.model.Video
import com.sluggyard.tv.ui.screens.player.PlayerNextEpisodeRules
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class EpisodeNumberingTest {
    private fun video(id: String, season: Int, episode: Int) =
        Video(id = id, title = id, released = null, thumbnail = null, season = season, episode = episode, overview = null)

    @Test
    fun `show-wide numbering becomes season numbering and specials stay separate`() {
        val raw = (1..2).map { 0 to it } + (1..12).map { 1 to it } + (13..24).map { 2 to it }
        val order = seasonLocalEpisodeOrder(raw)
        assertEquals((1..2).map { 0 to it } + (1..12).map { 1 to it } + (1..12).map { 2 to it }, order)

        val items = order.map { CwEpisodeOrderItem(it.first, it.second) }
        fun next(season: Int, episode: Int) =
            ContinueWatchingMembership.nextEpisodeAfter(items, season, episode, showUnaired = true)
        assertEquals(CwEpisodeOrderItem(2, 10), next(2, 9))
        assertEquals(CwEpisodeOrderItem(2, 1), next(1, 12))
        assertNull(next(2, 12))
    }

    @Test
    fun `a season missing its first episode is not renumbered`() {
        assertEquals(listOf(1 to 2, 1 to 3, 1 to 4), seasonLocalEpisodeOrder(listOf(1 to 2, 1 to 3, 1 to 4)))
    }

    @Test
    fun `player shows and requests the season number of the next episode`() {
        val videos = (1..12).map { video("a$it", 1, it) } + (13..24).map { video("b$it", 2, it) }
        val next = PlayerNextEpisodeRules.resolveNextEpisode(videos, 2, 20, "b20")!!
        assertEquals(9, PlayerNextEpisodeRules.seasonLocalEpisode(videos, next))
    }

    @Test
    fun `the last special does not roll into season one`() {
        val videos = listOf(video("s1", 0, 1), video("s2", 0, 2), video("e1", 1, 1))
        assertEquals("s2", PlayerNextEpisodeRules.resolveNextEpisode(videos, 0, 1, "s1")?.id)
        assertNull(PlayerNextEpisodeRules.resolveNextEpisode(videos, 0, 2, "s2"))
    }

    @Test
    fun `next up asks sources for the exact episode`() {
        assertEquals("tt1:2:9", episodeStreamId("tt1", 2, 9))
        assertEquals("tt1:2:8", episodeStreamId("tt1:2:8", 2, 8))
        assertEquals("tmdb:5:1:3", episodeStreamId("tmdb:5", 1, 3))
        assertEquals("kitsu:7:3", episodeStreamId("kitsu:7:3", 1, 3))
        assertEquals("tt9", episodeStreamId("tt9", null, null))
    }
}
