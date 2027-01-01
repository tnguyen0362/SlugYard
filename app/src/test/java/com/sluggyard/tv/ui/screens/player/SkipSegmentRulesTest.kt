package com.sluggyard.tv.ui.screens.player

import com.sluggyard.tv.data.local.NextEpisodeThresholdMode
import com.sluggyard.tv.data.remote.api.ArmEntry
import com.sluggyard.tv.data.repository.SkipInterval
import com.sluggyard.tv.data.repository.malEntryForSeason
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SkipSegmentRulesTest {
    private val duration = 24 * 60_000L
    private fun segment(type: String, start: Double, end: Double) = SkipInterval(start, end, type, "test")

    @Test
    fun `normal segments pass and misplaced ones do not`() {
        assertTrue(SkipSegmentRules.isPlausible(segment("intro", 60.0, 150.0), duration))
        assertTrue(SkipSegmentRules.isPlausible(segment("ed", 1_310.0, 1_400.0), duration))
        assertFalse(SkipSegmentRules.isPlausible(segment("intro", 60.0, 1_500.0), duration))
        assertFalse(SkipSegmentRules.isPlausible(segment("outro", 30.0, 120.0), duration))
        assertFalse(SkipSegmentRules.isPlausible(segment("op", 90.0, 90.0), duration))
    }

    @Test
    fun `mistimed credits do not open up next at the start of an episode`() {
        fun shows(positionMs: Long) = PlayerNextEpisodeRules.shouldShowNextEpisodeCard(
            positionMs, duration, listOf(segment("outro", 30.0, 120.0)),
            NextEpisodeThresholdMode.PERCENTAGE, 97f, 2f,
        )
        assertFalse(shows(60_000L))
        assertTrue(shows(duration - 60_000L))
    }

    @Test
    fun `anime skip times never come from another season`() {
        val labelled = listOf(ArmEntry(season = 1, myanimelist = 10), ArmEntry(season = 2, myanimelist = 20))
        assertEquals(20, malEntryForSeason(labelled, 2)?.myanimelist)
        assertNull(malEntryForSeason(labelled, 3))
        assertEquals(11, malEntryForSeason(listOf(ArmEntry(myanimelist = 10), ArmEntry(myanimelist = 11)), 2)?.myanimelist)
    }
}
