package com.sluggyard.tv.ui.screens.player

import com.sluggyard.tv.data.local.NextEpisodeThresholdMode
import com.sluggyard.tv.data.repository.SkipInterval
import com.sluggyard.tv.domain.model.Video
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PlayerNextEpisodeRulesTest {

    @Test
    fun `anime is eligible for episodic next episode state`() {
        assertTrue(PlayerNextEpisodeRules.isSeriesLikeContentType("anime"))
    }

    @Test
    fun `show and tvshow labels stay eligible for up next`() {
        assertTrue(PlayerNextEpisodeRules.isSeriesLikeContentType("show"))
        assertTrue(PlayerNextEpisodeRules.isSeriesLikeContentType("tvshow"))
        assertFalse(PlayerNextEpisodeRules.isSeriesLikeContentType("movie"))
    }

    @Test
    fun `stale eof with no playhead is not the end of a new load`() {
        val durationMs = 24 * 60_000L
        assertFalse(
            PlayerNextEpisodeRules.resolveMpvPlaybackEnded(
                eofReached = true,
                timePosMs = null,
                durationMs = durationMs,
                wasEnded = false,
                lastTimePosMs = 0L,
            )
        )
        assertFalse(
            PlayerNextEpisodeRules.resolveMpvPlaybackEnded(
                eofReached = true,
                timePosMs = 0L,
                durationMs = durationMs,
                wasEnded = false,
                lastTimePosMs = 0L,
            )
        )
    }

    @Test
    fun `eof mid file is not a finished watch`() {
        val durationMs = 24 * 60_000L
        assertFalse(
            PlayerNextEpisodeRules.resolveMpvPlaybackEnded(
                eofReached = true,
                timePosMs = 10 * 60_000L,
                durationMs = durationMs,
                wasEnded = false,
                lastTimePosMs = 10 * 60_000L,
            )
        )
    }

    @Test
    fun `empty catalog list does not replace a list that has a successor`() {
        val current = listOf(ep(1, 1, "tt:1:1"), ep(1, 2, "tt:1:2"))
        assertFalse(
            PlayerNextEpisodeRules.shouldReplaceEpisodeList(
                currentVideos = current,
                incomingVideos = emptyList(),
                currentSeason = 1,
                currentEpisode = 1,
                currentVideoId = "tt:1:1",
            )
        )
        assertTrue(
            PlayerNextEpisodeRules.shouldReplaceEpisodeList(
                currentVideos = current,
                incomingVideos = listOf(ep(1, 1, "tt:1:1"), ep(1, 2, "tt:1:3")),
                currentSeason = 1,
                currentEpisode = 1,
                currentVideoId = "tt:1:1",
            )
        )
    }

    @Test
    fun `mpv eof arms the end prompt when time-pos disappears`() {
        val durationMs = 24 * 60_000L
        assertTrue(
            PlayerNextEpisodeRules.resolveMpvPlaybackEnded(
                eofReached = true,
                timePosMs = null,
                durationMs = durationMs,
                wasEnded = false,
                lastTimePosMs = durationMs - 4_000L,
            )
        )
    }

    @Test
    fun `mpv missing time-pos in the middle of the file is not the end`() {
        val durationMs = 24 * 60_000L
        assertFalse(
            PlayerNextEpisodeRules.resolveMpvPlaybackEnded(
                eofReached = false,
                timePosMs = null,
                durationMs = durationMs,
                wasEnded = false,
                lastTimePosMs = 8 * 60_000L,
            )
        )
    }

    @Test
    fun `mpv poll that skips the 500ms window still counts as the end`() {
        val durationMs = 24 * 60_000L
        // Last real sample was 800ms before the end — outside the 500ms window —
        // and the next poll finds time-pos unavailable.
        assertFalse(
            PlayerNextEpisodeRules.resolveMpvPlaybackEnded(
                eofReached = false,
                timePosMs = durationMs - 800L,
                durationMs = durationMs,
                wasEnded = false,
                lastTimePosMs = durationMs - 2_000L,
            )
        )
        assertTrue(
            PlayerNextEpisodeRules.resolveMpvPlaybackEnded(
                eofReached = false,
                timePosMs = null,
                durationMs = durationMs,
                wasEnded = false,
                lastTimePosMs = durationMs - 800L,
            )
        )
    }

    @Test
    fun `mpv seek backward clears a latched end`() {
        val durationMs = 24 * 60_000L
        assertFalse(
            PlayerNextEpisodeRules.resolveMpvPlaybackEnded(
                eofReached = false,
                timePosMs = durationMs - 30_000L,
                durationMs = durationMs,
                wasEnded = true,
                lastTimePosMs = durationMs - 200L,
            )
        )
        assertFalse(
            PlayerNextEpisodeRules.resolveMpvPlaybackEnded(
                eofReached = true,
                timePosMs = durationMs - 30_000L,
                durationMs = durationMs,
                wasEnded = true,
                lastTimePosMs = durationMs - 200L,
            )
        )
    }

    @Test
    fun `details episode list is adopted only when the catalog list has no successor`() {
        val current = listOf(ep(1, 1), ep(1, 2))
        val supplied = listOf(ep(1, 1, "tt:1:1"), ep(1, 2, "tt:1:2"))
        assertFalse(
            PlayerNextEpisodeRules.shouldAdoptSuppliedEpisodeList(
                currentVideos = current,
                suppliedVideos = supplied,
                currentSeason = 1,
                currentEpisode = 1,
                currentVideoId = "s1e1",
            )
        )
        assertTrue(
            PlayerNextEpisodeRules.shouldAdoptSuppliedEpisodeList(
                currentVideos = emptyList(),
                suppliedVideos = supplied,
                currentSeason = 1,
                currentEpisode = 1,
                currentVideoId = "tt:1:1",
            )
        )
        assertFalse(
            PlayerNextEpisodeRules.shouldAdoptSuppliedEpisodeList(
                currentVideos = emptyList(),
                suppliedVideos = listOf(ep(1, 1, "tt:1:1")),
                currentSeason = 1,
                currentEpisode = 1,
                currentVideoId = "tt:1:1",
            )
        )
    }

    @Test
    fun `episode identity falls back to stremio video id`() {
        assertEquals(
            2 to 9,
            PlayerNextEpisodeRules.resolveEpisodeIdentity("kitsu:45823:2:9", null, null),
        )
    }

    @Test
    fun `explicit episode identity wins over video id fallback`() {
        assertEquals(
            3 to 4,
            PlayerNextEpisodeRules.resolveEpisodeIdentity("kitsu:45823:2:9", 3, 4),
        )
    }

    private fun ep(season: Int?, episode: Int?, id: String = "s${season}e${episode}") =
        Video(
            id = id,
            title = id,
            released = null,
            thumbnail = null,
            season = season,
            episode = episode,
            overview = null
        )

    private fun outro(startSec: Double, endSec: Double, type: String = "outro") =
        SkipInterval(startTime = startSec, endTime = endSec, type = type, provider = "test")

    @Test
    fun `advances to next episode in same season`() {
        val videos = listOf(ep(1, 1), ep(1, 2), ep(1, 3))
        val next = PlayerNextEpisodeRules.resolveNextEpisode(videos, currentSeason = 1, currentEpisode = 2)
        assertEquals("s1e3", next?.id)
    }

    @Test
    fun `crosses into next season after the season finale`() {
        val videos = listOf(ep(1, 1), ep(1, 2), ep(2, 1))
        val next = PlayerNextEpisodeRules.resolveNextEpisode(videos, currentSeason = 1, currentEpisode = 2)
        assertEquals("s2e1", next?.id)
    }

    @Test
    fun `returns null after the very last episode`() {
        val videos = listOf(ep(1, 1), ep(1, 2))
        val next = PlayerNextEpisodeRules.resolveNextEpisode(videos, currentSeason = 1, currentEpisode = 2)
        assertNull(next)
    }

    @Test
    fun `returns null when the current episode is not in the list`() {
        val videos = listOf(ep(1, 1), ep(1, 2))
        val next = PlayerNextEpisodeRules.resolveNextEpisode(videos, currentSeason = 3, currentEpisode = 9)
        assertNull(next)
    }

    @Test
    fun `absolute numbering advances by episode when the caller has no season`() {
        val videos = listOf(ep(1, 5), ep(1, 6), ep(1, 7))
        val next = PlayerNextEpisodeRules.resolveNextEpisode(videos, currentSeason = null, currentEpisode = 6)
        assertEquals("s1e7", next?.id)
    }

    @Test
    fun `absolute numbering advances when the meta videos also lack a season`() {
        val videos = listOf(ep(null, 5, "e5"), ep(null, 6, "e6"), ep(null, 7, "e7"))
        val next = PlayerNextEpisodeRules.resolveNextEpisode(videos, currentSeason = null, currentEpisode = 6)
        assertEquals("e7", next?.id)
    }

    @Test
    fun `absolute numbering returns null after the last episode`() {
        val videos = listOf(ep(null, 5, "e5"), ep(null, 6, "e6"))
        val next = PlayerNextEpisodeRules.resolveNextEpisode(videos, currentSeason = null, currentEpisode = 6)
        assertNull(next)
    }

    @Test
    fun `video id match wins when player season-local number disagrees with absolute meta`() {
        // Meta S2 uses absolute 13/21; player was launched with :2:9 / episode=9.
        val videos = listOf(
            ep(2, 13, "tt1:2:1"),
            ep(2, 21, "tt1:2:9"),
            ep(2, 22, "tt1:2:10"),
        )
        val next = PlayerNextEpisodeRules.resolveNextEpisode(
            videos = videos,
            currentSeason = 2,
            currentEpisode = 9,
            currentVideoId = "tt1:2:9",
        )
        assertEquals("tt1:2:10", next?.id)
    }

    @Test
    fun `id-encoded season episode finds current without currentVideoId exact match`() {
        val videos = listOf(
            ep(2, 13, "tt1:2:1"),
            ep(2, 21, "tt1:2:9"),
            ep(2, 22, "tt1:2:10"),
        )
        val next = PlayerNextEpisodeRules.resolveNextEpisode(
            videos = videos,
            currentSeason = 2,
            currentEpisode = 9,
        )
        assertEquals("tt1:2:10", next?.id)
    }

    @Test
    fun `up next surfaces at outro start even when a long post-credits tail remains`() {
        val durationMs = 24 * 60_000L
        val outroStartMs = 20 * 60_000L
        assertTrue(
            PlayerNextEpisodeRules.shouldShowNextEpisodeCard(
                positionMs = outroStartMs,
                durationMs = durationMs,
                skipIntervals = listOf(outro(startSec = 20 * 60.0, endSec = 21.5 * 60.0)),
                thresholdMode = NextEpisodeThresholdMode.PERCENTAGE,
                thresholdPercent = 95f,
                thresholdMinutesBeforeEnd = 2f,
            )
        )
        assertFalse(
            PlayerNextEpisodeRules.shouldShowNextEpisodeCard(
                positionMs = outroStartMs - 5_000L,
                durationMs = durationMs,
                skipIntervals = listOf(outro(startSec = 20 * 60.0, endSec = 21.5 * 60.0)),
                thresholdMode = NextEpisodeThresholdMode.PERCENTAGE,
                thresholdPercent = 95f,
                thresholdMinutesBeforeEnd = 2f,
            )
        )
    }

    @Test
    fun `credits label is treated as an outro trigger`() {
        val durationMs = 30 * 60_000L
        assertTrue(
            PlayerNextEpisodeRules.shouldShowNextEpisodeCard(
                positionMs = 28 * 60_000L,
                durationMs = durationMs,
                skipIntervals = listOf(outro(startSec = 27 * 60.0, endSec = 30 * 60.0, type = "credits")),
                thresholdMode = NextEpisodeThresholdMode.PERCENTAGE,
                thresholdPercent = 95f,
                thresholdMinutesBeforeEnd = 2f,
            )
        )
    }

    @Test
    fun `without outro data percent threshold still applies`() {
        val durationMs = 20 * 60_000L
        assertFalse(
            PlayerNextEpisodeRules.shouldShowNextEpisodeCard(
                positionMs = (durationMs * 0.85).toLong(),
                durationMs = durationMs,
                skipIntervals = emptyList(),
                thresholdMode = NextEpisodeThresholdMode.PERCENTAGE,
                thresholdPercent = 90f,
                thresholdMinutesBeforeEnd = 2f,
            )
        )
        assertTrue(
            PlayerNextEpisodeRules.shouldShowNextEpisodeCard(
                positionMs = (durationMs * 0.91).toLong(),
                durationMs = durationMs,
                skipIntervals = emptyList(),
                thresholdMode = NextEpisodeThresholdMode.PERCENTAGE,
                thresholdPercent = 90f,
                thresholdMinutesBeforeEnd = 2f,
            )
        )
    }

    @Test
    fun `without outro data remaining-time floor surfaces up next before late percent`() {
        // 60 min file → 8% floor clamps to 180s max; 95% is at 57:00.
        val durationMs = 60 * 60_000L
        val nearEndMs = durationMs - 150_000L
        assertTrue(
            PlayerNextEpisodeRules.shouldShowNextEpisodeCard(
                positionMs = nearEndMs,
                durationMs = durationMs,
                skipIntervals = emptyList(),
                thresholdMode = NextEpisodeThresholdMode.PERCENTAGE,
                thresholdPercent = 95f,
                thresholdMinutesBeforeEnd = 2f,
            )
        )
        assertFalse(
            PlayerNextEpisodeRules.shouldShowNextEpisodeCard(
                positionMs = durationMs - 200_000L,
                durationMs = durationMs,
                skipIntervals = emptyList(),
                thresholdMode = NextEpisodeThresholdMode.PERCENTAGE,
                // Keep percent gate above this playhead so only the remaining-time floor is tested.
                thresholdPercent = 99f,
                thresholdMinutesBeforeEnd = 2f,
            )
        )
    }

    private fun tvEp(season: Int, episode: Int) = ep(season, episode, id = "tt1:$season:$episode")

    @Test
    fun `previousEpisodes spans earlier seasons and skips specials`() {
        val videos = listOf(tvEp(0, 1), tvEp(1, 1), tvEp(1, 2), tvEp(2, 1), tvEp(2, 2), tvEp(2, 3))

        val previous = PlayerNextEpisodeRules.previousEpisodes(
            videos = videos.shuffled(),
            currentSeason = 2,
            currentEpisode = 2,
            currentVideoId = "tt1:2:2",
        )

        assertEquals(listOf("tt1:1:1", "tt1:1:2", "tt1:2:1"), previous.map { it.id })
    }

    @Test
    fun `previousEpisodes is empty for the first episode or an unknown one`() {
        val videos = listOf(tvEp(1, 1), tvEp(1, 2))

        assertTrue(PlayerNextEpisodeRules.previousEpisodes(videos, 1, 1, "tt1:1:1").isEmpty())
        assertTrue(PlayerNextEpisodeRules.previousEpisodes(videos, 5, 9, "tt1:5:9").isEmpty())
    }

    @Test
    fun `previousEpisodes of a special only includes earlier specials`() {
        val videos = listOf(tvEp(0, 1), tvEp(0, 2), tvEp(1, 1))

        val previous = PlayerNextEpisodeRules.previousEpisodes(videos, 0, 2, "tt1:0:2")

        assertEquals(listOf("tt1:0:1"), previous.map { it.id })
    }
}
