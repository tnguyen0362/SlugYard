package com.sluggyard.tv.ui.screens.player

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PostPlayResetRulesTest {

    private val nextInfo = NextEpisodeInfo(
        videoId = "v1",
        season = 1,
        episode = 2,
        title = "Ep",
        thumbnail = null,
        overview = null,
        released = null,
        hasAired = true,
        unairedMessage = null,
    )

    @Test
    fun `ended playback does not reset while next episode autoplay search is active`() {
        val state = PlayerUiState(
            postPlayMode = PostPlayMode.AutoPlay(
                nextEpisode = nextInfo,
                searching = true,
            )
        )

        assertFalse(
            shouldResetPostPlayStateAfterPlaybackEnded(
                state = state,
                hasInFlightNextEpisodeAutoPlay = true
            )
        )
    }

    @Test
    fun `ended playback does not reset while up next card is visible`() {
        // Plain AutoPlay used to be wiped on STATE_ENDED — keep the card.
        assertFalse(
            shouldResetPostPlayStateAfterPlaybackEnded(
                state = PlayerUiState(
                    postPlayMode = PostPlayMode.AutoPlay(nextEpisode = nextInfo),
                ),
                hasInFlightNextEpisodeAutoPlay = false,
            )
        )
    }

    @Test
    fun `ended playback does not reset during next episode autoplay countdown`() {
        val state = PlayerUiState(
            postPlayMode = PostPlayMode.AutoPlay(
                nextEpisode = nextInfo,
                countdownSec = 2,
            )
        )

        assertFalse(
            shouldResetPostPlayStateAfterPlaybackEnded(
                state = state,
                hasInFlightNextEpisodeAutoPlay = true
            )
        )
    }

    @Test
    fun `natural end leaves only when no next-episode prompt is up`() {
        val next = PostPlayMode.AutoPlay(nextEpisode = nextInfo)
        assertFalse(
            shouldDispatchNaturalPlaybackEnd(
                playbackEnded = true,
                hasError = false,
                pendingExitReason = null,
                postPlayMode = next,
                confirmNextEpisodeOnEnd = false,
            )
        )
        assertFalse(
            shouldDispatchNaturalPlaybackEnd(
                playbackEnded = true,
                hasError = false,
                pendingExitReason = null,
                postPlayMode = null,
                confirmNextEpisodeOnEnd = true,
            )
        )
        assertTrue(
            shouldDispatchNaturalPlaybackEnd(
                playbackEnded = true,
                hasError = false,
                pendingExitReason = null,
                postPlayMode = null,
                confirmNextEpisodeOnEnd = false,
            )
        )
    }

    @Test
    fun `ended playback resets when no post play flow is active`() {
        assertTrue(
            shouldResetPostPlayStateAfterPlaybackEnded(
                state = PlayerUiState(),
                hasInFlightNextEpisodeAutoPlay = false
            )
        )
    }

    @Test
    fun `ended playback does not reset while still watching prompt is active`() {
        assertFalse(
            shouldResetPostPlayStateAfterPlaybackEnded(
                state = PlayerUiState(
                    postPlayMode = PostPlayMode.StillWatching(nextEpisode = nextInfo)
                ),
                hasInFlightNextEpisodeAutoPlay = false
            )
        )
    }
}
