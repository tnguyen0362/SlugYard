package com.sluggyard.tv.ui.screens.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SkipLookupIdTest {
    @Test
    fun `an id the skip services know wins over a tmdb parent id`() {
        assertEquals("tt1:2:9", pickSkipLookupId(listOf("tmdb:55", "tt1:2:9", null)))
        assertEquals("kitsu:7:3", pickSkipLookupId(listOf("tmdb:55", "kitsu:7:3")))
        assertNull(pickSkipLookupId(listOf("tmdb:55", "", null)))
    }
}
