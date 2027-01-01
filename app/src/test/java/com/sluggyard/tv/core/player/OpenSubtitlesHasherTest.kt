package com.sluggyard.tv.core.player

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class OpenSubtitlesHasherTest {

    @Test
    fun `full response is not the requested tail of the file`() {
        assertFalse(
            OpenSubtitlesHasher.openSubtitlesRangeIsUsable(
                statusCode = 200,
                contentRange = null,
                offset = 1_000_000L,
                length = 65_536L,
            )
        )
    }

    @Test
    fun `partial response covering the requested bytes is usable`() {
        assertTrue(
            OpenSubtitlesHasher.openSubtitlesRangeIsUsable(
                statusCode = 206,
                contentRange = "bytes 0-65535/9000000",
                offset = 0L,
                length = 65_536L,
            )
        )
    }

    @Test
    fun `partial response for a different range is not usable`() {
        assertFalse(
            OpenSubtitlesHasher.openSubtitlesRangeIsUsable(
                statusCode = 206,
                contentRange = "bytes 0-65535/9000000",
                offset = 8_934_464L,
                length = 65_536L,
            )
        )
    }
}
