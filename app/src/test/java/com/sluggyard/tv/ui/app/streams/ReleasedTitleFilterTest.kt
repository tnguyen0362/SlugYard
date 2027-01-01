package com.sluggyard.tv.ui.app.streams

import com.sluggyard.tv.data.remote.api.TmdbApi
import io.mockk.coEvery
import io.mockk.mockk
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.IOException
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset

class ReleasedTitleFilterTest {
    private data class Title(val id: String, val type: String, val info: String?)

    private val clock = Clock.fixed(Instant.parse("2026-06-15T00:00:00Z"), ZoneOffset.UTC)

    private suspend fun ReleasedTitleFilter.ids(vararg titles: Title) =
        keepReleased(titles.toList(), { it.id }, { it.type }, { it.info }).map { it.id }

    @Test
    fun `hides movies still in cinemas and keeps order`() = runTest {
        val filter = ReleasedTitleFilter(
            status = { id, _ ->
                if (id == "cinema") DigitalReleasePolicy.Status.NOT_YET else DigitalReleasePolicy.Status.AVAILABLE
            },
            clock = clock,
        )
        assertEquals(
            listOf("out", "undated"),
            filter.ids(
                Title("out", "movie", "2026"),
                Title("cinema", "movie", "2026"),
                Title("future", "movie", "2027"),
                Title("undated", "movie", null),
            ),
        )
    }

    @Test
    fun `older titles never touch the network`() = runTest {
        val filter = ReleasedTitleFilter(status = { _, _ -> error("unexpected lookup") }, clock = clock)
        assertEquals(listOf("old", "show"), filter.ids(Title("old", "movie", "2014"), Title("show", "series", "2011-2019")))
    }

    @Test
    fun `unanswered lookups keep the title`() = runTest {
        val filter = ReleasedTitleFilter(status = { _, _ -> awaitCancellation() }, clock = clock)
        assertEquals(listOf("slow"), filter.ids(Title("slow", "movie", "2026")))
    }

    @Test
    fun `a failed release lookup is retried instead of remembered`() = runTest {
        var calls = 0
        val api = mockk<TmdbApi>()
        coEvery { api.getMovieReleaseDates(any(), any()) } answers { calls++; throw IOException("offline") }
        val lookup = DigitalReleaseLookup(api, apiKey = "test")

        lookup.movieStatus("tmdb:1", "movie")
        lookup.movieStatus("tmdb:1", "movie")

        assertEquals(2, calls)
    }
}
