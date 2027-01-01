package com.sluggyard.tv.ui.app.streams

import com.sluggyard.tv.core.aggregation.ReleaseVisibilityPolicy
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withTimeoutOrNull
import java.time.Clock
import java.time.LocalDate

/**
 * Drops titles nobody can watch at home yet from browse, search and related lists.
 *
 * Addon catalogs usually carry only a year, which cannot tell a film still in cinemas (or due
 * in December) from one already streaming. Recent and undated titles are therefore checked with
 * [status]; older ones skip the network. Missing or late answers keep the title.
 */
class ReleasedTitleFilter(
    private val status: suspend (id: String, type: String) -> DigitalReleasePolicy.Status,
    private val clock: Clock = Clock.systemUTC(),
) {
    private val permits = Semaphore(MAX_CONCURRENT_LOOKUPS)

    suspend fun <T> keepReleased(
        items: List<T>,
        id: (T) -> String,
        type: (T) -> String?,
        releaseInfo: (T) -> String? = { null },
    ): List<T> = coroutineScope {
        items.map { item ->
            async {
                val info = releaseInfo(item)
                val contentType = type(item)
                when {
                    !ReleaseVisibilityPolicy.isVisible(info, hideUnreleased = true, clock) -> false
                    contentType == null || !needsLookup(info) -> true
                    else -> permits.withPermit {
                        withTimeoutOrNull(LOOKUP_TIMEOUT_MS) { status(id(item), contentType) }
                    } != DigitalReleasePolicy.Status.NOT_YET
                }
            }
        }.awaitAll().let { keep -> items.filterIndexed { index, _ -> keep[index] } }
    }

    private fun needsLookup(releaseInfo: String?): Boolean {
        val year = releaseInfo?.trim()?.take(4)?.toIntOrNull() ?: return true
        return year >= LocalDate.now(clock).year - 1
    }

    private companion object {
        const val MAX_CONCURRENT_LOOKUPS = 12
        const val LOOKUP_TIMEOUT_MS = 3_000L
    }
}
