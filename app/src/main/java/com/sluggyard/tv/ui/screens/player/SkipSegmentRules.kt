package com.sluggyard.tv.ui.screens.player

import com.sluggyard.tv.data.repository.SkipInterval

/** Sanity checks for crowd-sourced skip times, which are sometimes timed to a different cut. */
internal object SkipSegmentRules {
    /** An opening or recap cannot run into the last part of the episode. */
    private const val OPENING_MUST_END_BEFORE_FRACTION = 0.75

    /** Credits cannot start in the first half; trusting that would jump to the next episode. */
    private const val CREDITS_MUST_START_AFTER_FRACTION = 0.5

    fun isPlausible(interval: SkipInterval, durationMs: Long): Boolean {
        if (!interval.startTime.isFinite() || interval.startTime < 0.0) return false
        if (interval.endTime <= interval.startTime) return false
        if (durationMs <= 0L) return true
        val durationSec = durationMs / 1_000.0
        return if (PlayerNextEpisodeRules.isOutroLikeType(interval.type)) {
            interval.startTime in durationSec * CREDITS_MUST_START_AFTER_FRACTION..durationSec
        } else {
            interval.endTime <= durationSec * OPENING_MUST_END_BEFORE_FRACTION
        }
    }
}
