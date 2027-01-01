package com.sluggyard.tv.ui.screens.player

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class StaleAfterStopTest {
    @Test
    fun `only a long stop rebuilds the player`() {
        val start = 1_000L
        assertFalse(isStaleAfterStop(0L, 99_999_999L))
        assertFalse(isStaleAfterStop(start, start + 60_000L))
        assertTrue(isStaleAfterStop(start, start + 8 * 3_600_000L))
    }
}
