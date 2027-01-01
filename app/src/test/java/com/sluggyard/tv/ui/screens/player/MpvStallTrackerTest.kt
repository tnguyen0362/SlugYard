package com.sluggyard.tv.ui.screens.player

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class MpvStallTrackerTest {
    private val tracker = MpvStallTracker()
    private var now = 1_000L

    /** Samples once a second at a fixed position; returns whether a stall was reported. */
    private fun frozen(positionMs: Long, seconds: Int, shouldBePlaying: Boolean = true): Boolean =
        (1..seconds).map { now += 1_000; tracker.sample(positionMs, now, shouldBePlaying) }.any { it }

    @Test
    fun aPausedPictureIsNotAStall() = assertFalse(frozen(5_000, 300, shouldBePlaying = false))

    @Test
    fun shortBufferingIsNotAStall() {
        assertFalse(frozen(5_000, 30))
        assertFalse(frozen(6_000, 30))
    }

    @Test
    fun aDeadLinkIsReopenedTwiceThenReplaced() {
        assertTrue(frozen(5_000, 40))
        assertEquals(MpvStallTracker.Action.RECOVER, tracker.nextAction())
        assertTrue(frozen(6_000, 40))
        assertEquals(MpvStallTracker.Action.RECOVER, tracker.nextAction())
        assertTrue(frozen(7_000, 40))
        assertEquals(MpvStallTracker.Action.GIVE_UP, tracker.nextAction())
    }

    @Test
    fun healthyPlaybackEarnsFreshAttempts() {
        repeat(3) { assertTrue(frozen(5_000L + it, 40)) }
        tracker.sample(120_000, ++now, true)
        assertTrue(frozen(120_000, 40))
        assertEquals(MpvStallTracker.Action.RECOVER, tracker.nextAction())
    }
}
