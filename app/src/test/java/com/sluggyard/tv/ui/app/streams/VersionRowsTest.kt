package com.sluggyard.tv.ui.app.streams

import com.sluggyard.tv.core.streamresolution.StreamCacheState
import org.junit.Assert.assertEquals
import org.junit.Test

class VersionRowsTest {
    private fun stream(id: String, title: String, state: StreamCacheState) =
        StreamCandidate(id, title, "src", null, state)

    @Test
    fun `ready versions come first, best quality on top, with unique stable keys`() {
        val rows = versionRows(
            listOf(
                StreamGroup(
                    "a",
                    "A",
                    StreamGroupState.Content(
                        listOf(
                            stream("1", "Show 1080p", StreamCacheState.CACHED),
                            stream("2", "Show 2160p DV", StreamCacheState.NOT_CACHED),
                            stream("3", "Show 2160p HDR10", StreamCacheState.CACHED),
                            stream("3", "Show 720p", StreamCacheState.CACHED),
                        ),
                    ),
                ),
            ),
        )
        assertEquals(
            listOf("Ready to play", "4K HDR", "1080p", "720p", "May need to download first", "4K Dolby Vision"),
            rows.map {
                when (it) {
                    is VersionRow.Heading -> it.title
                    is VersionRow.Version -> StreamPresentation.qualityLabel(it.stream)
                }
            },
        )
        assertEquals(rows.size, rows.map { it.key }.toSet().size)
    }
}
