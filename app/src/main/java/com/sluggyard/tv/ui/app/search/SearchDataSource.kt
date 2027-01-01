package com.sluggyard.tv.ui.app.search

import com.sluggyard.tv.core.addonprotocol.AddonManifestPolicy
import com.sluggyard.tv.core.addonprotocol.AddonRegistryState
import com.sluggyard.tv.core.addonprotocol.AddonTransportResult
import com.sluggyard.tv.core.addonprotocol.StremioAddonGateway
import com.sluggyard.tv.core.addonprotocol.StremioResponseDecoder
import com.sluggyard.tv.ui.app.home.HomePoster
import com.sluggyard.tv.ui.app.posterDedupeKey
import com.sluggyard.tv.ui.app.streams.ReleasedTitleFilter
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.IOException

/**
 * Fan-out text search across every enabled addon's search-eligible catalogs.
 *
 * Mirrors [com.sluggyard.tv.ui.app.home.HomeDataSource]'s addon-protocol bridging, but
 * targets catalogs that declare a "search" extra (Stremio's `extra: [{name: "search"}]` contract)
 * instead of home-eligible (no-required-extra) catalogs. A failing addon or catalog is dropped
 * from the merged result rather than failing the whole search, since a partial result set is
 * always more useful to a user typing a live query than an all-or-nothing failure.
 */
class SearchDataSource(
    private val registrySnapshot: suspend () -> AddonRegistryState,
    private val gateway: StremioAddonGateway,
    /** Null when the viewer chose to see unreleased titles. */
    private val releasedTitles: suspend () -> ReleasedTitleFilter? = { null },
) {
    private val recent = object : LinkedHashMap<String, List<HomePoster>>(0, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, List<HomePoster>>?) = size > RECENT_QUERIES
    }

    /**
     * Results so far, each emission extending the one before. The first source to answer is shown
     * at once; waiting for all of them held every poster back for the slowest one.
     */
    fun search(query: String): Flow<List<HomePoster>> = channelFlow {
        val trimmed = query.trim()
        if (trimmed.isBlank()) return@channelFlow
        val key = trimmed.lowercase()
        synchronized(recent) { recent[key] }?.let {
            send(it)
            return@channelFlow
        }

        val releaseFilter = releasedTitles()
        var failures = 0
        val found = LinkedHashMap<String, HomePoster>()
        val merging = Mutex()
        coroutineScope {
            registrySnapshot().enabledAddons.flatMap { addon ->
                AddonManifestPolicy.searchEligibleCatalogs(addon.manifest).map { catalog ->
                    launch {
                        val posters = try {
                            when (
                                val result = gateway.fetchCatalog(
                                    manifestUrl = addon.configuredManifestUrl ?: addon.manifestUrl,
                                    type = catalog.type,
                                    catalogId = catalog.id,
                                    extras = mapOf("search" to trimmed),
                                )
                            ) {
                                is AddonTransportResult.Success -> StremioResponseDecoder.catalogItems(result.value)
                                    .let { items ->
                                        releaseFilter?.keepReleased(
                                            items = items,
                                            id = { it.id },
                                            type = { it.type },
                                            releaseInfo = { it.releaseInfo },
                                        ) ?: items
                                    }
                                    .map { item ->
                                        HomePoster(
                                            id = item.id,
                                            title = item.title,
                                            imageUrl = item.posterUrl,
                                            addonId = addon.manifest.id,
                                            contentType = item.type,
                                            summary = item.description?.takeIf { it.isNotBlank() },
                                            backdropUrl = item.backgroundUrl?.takeIf { it.isNotBlank() },
                                            contentGenres = item.genres.take(2)
                                                .joinToString(" · ")
                                                .takeIf { it.isNotBlank() },
                                            ratingLabel = item.imdbRating?.takeIf { it.isNotBlank() },
                                            ratingSource = item.imdbRating
                                                ?.takeIf { it.isNotBlank() }
                                                ?.let { "IMDb" },
                                        )
                                    }
                                else -> null
                            }
                        } catch (cancelled: CancellationException) {
                            throw cancelled
                        } catch (_: Exception) {
                            null
                        }
                        merging.withLock {
                            if (posters == null) failures++
                            val before = found.size
                            posters.orEmpty().forEach { found.putIfAbsent(posterDedupeKey(it.contentType, it.id), it) }
                            if (found.size > before) send(found.values.toList())
                        }
                    }
                }
            }.joinAll()
        }
        if (found.isEmpty() && failures > 0) throw IOException("No search source answered")
        if (failures == 0) synchronized(recent) { recent[key] = found.values.toList() }
    }

    private companion object {
        const val RECENT_QUERIES = 24
    }
}
