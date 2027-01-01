package com.sluggyard.tv.data.repository

import com.sluggyard.tv.core.watchstate.seasonLocalEpisodeOrder
import com.sluggyard.tv.core.network.NetworkResult
import android.util.Log
import com.sluggyard.tv.data.local.TraktAuthDataStore
import com.sluggyard.tv.data.local.TraktSettingsDataStore
import com.sluggyard.tv.data.local.WatchProgressSource
import com.sluggyard.tv.data.local.WatchProgressPreferences
import com.sluggyard.tv.data.local.WatchedItemsPreferences
import com.sluggyard.tv.domain.model.WatchProgress
import com.sluggyard.tv.domain.model.WatchedItem
import com.sluggyard.tv.core.tmdb.TmdbService
import com.sluggyard.tv.core.watchstate.seriesContentId
import com.sluggyard.tv.domain.repository.MetaRepository
import com.sluggyard.tv.domain.repository.WatchProgressRepository
import com.sluggyard.tv.ui.app.data.LibraryWatchRepository
import com.sluggyard.tv.ui.app.data.WatchedMark
import com.sluggyard.tv.ui.screens.player.PlayerNextEpisodeRules
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
@OptIn(ExperimentalCoroutinesApi::class)
class WatchProgressRepositoryImpl @Inject constructor(
    private val watchProgressPreferences: WatchProgressPreferences,
    private val traktAuthDataStore: TraktAuthDataStore,
    private val traktSettingsDataStore: TraktSettingsDataStore,
    private val layoutPreferenceDataStore: com.sluggyard.tv.data.local.LayoutPreferenceDataStore,
    private val traktProgressService: TraktProgressService,
    private val watchedItemsPreferences: WatchedItemsPreferences,
    private val metaRepository: MetaRepository,
    private val tmdbService: TmdbService,
    private val profileManager: com.sluggyard.tv.core.profile.ProfileManager,
    private val libraryWatchRepository: LibraryWatchRepository,
) : WatchProgressRepository {
    companion object {
        private const val TAG = "WatchProgressRepo"
        private const val OPTIMISTIC_NEXT_UP_SEED_WINDOW_MS = 3 * 60_000L
    }

    private data class EpisodeMetadata(
        val title: String?,
        val thumbnail: String?,
        val runtimeMs: Long = 0L,
        val released: String? = null,
    )

    private data class ContentMetadata(
        val name: String?,
        val poster: String?,
        val backdrop: String?,
        val logo: String?,
        val episodes: Map<Pair<Int, Int>, EpisodeMetadata>,
        val runtimeMs: Long = 0L
    )

    private val syncScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val hydratedProgressIds = mutableSetOf<String>()

    private val metadataState = MutableStateFlow<Map<String, ContentMetadata>>(emptyMap())
    private val optimisticContinueWatchingUpdates = MutableSharedFlow<WatchProgress>(
        replay = 1,
        extraBufferCapacity = 16
    )
    private val metadataMutex = Mutex()
    private val inFlightMetadataKeys = mutableSetOf<String>()
    private val metadataHydrationLimit = 30

    private fun hydrateMetadata(progressList: List<WatchProgress>) {
        val sorted = progressList.sortedByDescending { it.lastWatched }
        val uniqueByContent = linkedMapOf<String, WatchProgress>()
        sorted.forEach { progress ->
            if (uniqueByContent.size < metadataHydrationLimit) {
                uniqueByContent.putIfAbsent(progress.contentId, progress)
            }
        }

        uniqueByContent.values.forEach { progress ->
            val contentId = progress.contentId
            if (contentId.isBlank()) return@forEach
            if (metadataState.value.containsKey(contentId)) return@forEach

            syncScope.launch {
                val shouldFetch = metadataMutex.withLock {
                    if (metadataState.value.containsKey(contentId)) return@withLock false
                    if (inFlightMetadataKeys.contains(contentId)) return@withLock false
                    inFlightMetadataKeys.add(contentId)
                    true
                }
                if (!shouldFetch) return@launch

                try {
                    val metadata = fetchContentMetadata(
                        contentId = contentId,
                        contentType = progress.contentType
                    ) ?: return@launch
                    metadataState.update { current ->
                        current + (contentId to metadata)
                    }
                } finally {
                    metadataMutex.withLock {
                        inFlightMetadataKeys.remove(contentId)
                    }
                }
            }
        }
    }

    private suspend fun fetchContentMetadata(
        contentId: String,
        contentType: String
    ): ContentMetadata? {
        val typeCandidates = buildList {
            val normalized = contentType.lowercase()
            if (normalized.isNotBlank()) add(normalized)
            if (normalized in listOf("series", "tv")) {
                add("series")
                add("tv")
            } else {
                add("movie")
            }
        }.distinct()

        val idCandidates = buildList {
            add(contentId)
            if (contentId.startsWith("tmdb:")) add(contentId.substringAfter(':'))
            if (contentId.startsWith("trakt:")) add(contentId.substringAfter(':'))
        }.distinct()

        for (type in typeCandidates) {
            for (candidateId in idCandidates) {
                val result = withTimeoutOrNull(3500) {
                    metaRepository.getMetaFromPrimaryAddon(type = type, id = candidateId)
                        .first { it !is NetworkResult.Loading }
                } ?: continue

                val meta = (result as? NetworkResult.Success)?.data ?: continue
                val episodes = meta.videos
                    .mapNotNull { video ->
                        val season = video.season ?: return@mapNotNull null
                        val episode = video.episode ?: return@mapNotNull null
                        (season to episode) to EpisodeMetadata(
                            title = video.title,
                            thumbnail = video.thumbnail,
                            runtimeMs = (video.runtime ?: 0).toLong() * 60_000L,
                            released = video.released,
                        )
                    }
                    .toMap()

                return ContentMetadata(
                    name = meta.name,
                    poster = meta.poster,
                    backdrop = meta.backdropUrl,
                    logo = meta.logo,
                    episodes = episodes,
                    runtimeMs = parseRuntimeToMs(meta.runtime)
                )
            }
        }
        return null
    }

    private fun enrichWithMetadata(
        progress: WatchProgress,
        metadataMap: Map<String, ContentMetadata>
    ): WatchProgress {
        val metadata = metadataMap[progress.contentId] ?: return progress
        val episodeMeta = if (progress.season != null && progress.episode != null) {
            metadata.episodes[progress.season to progress.episode]
        } else {
            null
        }
        val shouldOverrideName = progress.name.isBlank() || progress.name == progress.contentId
        val backdrop = progress.backdrop
            ?: metadata.backdrop
            ?: episodeMeta?.thumbnail

        val episodeRuntimeMs = episodeMeta?.runtimeMs ?: 0L
        val runtimeMs = episodeRuntimeMs.takeIf { it > 0 } ?: metadata.runtimeMs

        return progress.copy(
            name = if (shouldOverrideName) metadata.name ?: progress.name else progress.name,
            poster = progress.poster ?: metadata.poster,
            backdrop = backdrop,
            logo = progress.logo ?: metadata.logo,
            duration = if (progress.duration > 0) progress.duration
                       else if (runtimeMs > 0) runtimeMs
                       else progress.duration,
            episodeTitle = progress.episodeTitle ?: episodeMeta?.title
        )
    }

    @OptIn(FlowPreview::class)
    private fun useTraktProgressFlow(): Flow<Boolean> {
        return combine(
            traktAuthDataStore.isEffectivelyAuthenticated,
            traktSettingsDataStore.watchProgressSource
        ) { isEffectivelyAuthenticated, source ->
            source == WatchProgressSource.TRAKT && isEffectivelyAuthenticated
        }.debounce { useTrakt ->
            // Debounce only the false -> transition to avoid reacting to transient
            // auth unavailability during profile switches.  true→ is immediate.
            if (useTrakt) 0L else 300L
        }.distinctUntilChanged()
    }

    private suspend fun shouldUseTraktProgress(): Boolean = useTraktProgressFlow().first()

    private suspend fun hasEffectiveTraktConnection(): Boolean =
        traktAuthDataStore.isEffectivelyAuthenticated.first()

    private fun traktAllProgressFlow(): Flow<List<WatchProgress>> {
        return traktProgressService.observeAllProgress()
            .onStart {
                emit(emptyList())
            }
            .distinctUntilChanged()
    }

    override fun observeRemoteProgressLoaded(): Flow<Boolean> {
        return useTraktProgressFlow().flatMapLatest { useTrakt ->
            if (useTrakt) {
                traktProgressService.observeRemoteProgressLoaded()
            } else {
                kotlinx.coroutines.flow.flowOf(true)
            }
        }.distinctUntilChanged()
    }

    override val allProgress: Flow<List<WatchProgress>>
        get() = useTraktProgressFlow()
            .flatMapLatest { useTraktProgress ->
                if (useTraktProgress) {
                    // Merge Trakt remote progress with local-only entries that use
                    // non-Trakt-compatible IDs (kitsu:, mal:, anilist:, etc.).
                    // Trakt will never return these IDs, so they must come from local storage.
                    combine(
                        traktAllProgressFlow(),
                        watchProgressPreferences.allProgress
                    ) { traktItems, localItems ->
                        val localNonTraktItems = localItems.filter { !isTraktCompatibleId(it.contentId) }
                        if (localNonTraktItems.isEmpty()) {
                            traktItems
                        } else {
                            val traktKeys = traktItems.map { progressKey(it) }.toSet()
                            val merged = traktItems.toMutableList()
                            localNonTraktItems.forEach { localItem ->
                                val key = progressKey(localItem)
                                if (key !in traktKeys) {
                                    merged.add(localItem)
                                }
                            }
                            merged.sortedByDescending { it.lastWatched }
                        }
                    }
                } else {
                    watchProgressPreferences.allProgress
                        .onEach { items ->
                            val needsArtwork = items.filter {
                                it.poster == null && it.backdrop == null && it.contentId !in hydratedProgressIds
                            }
                            if (needsArtwork.isNotEmpty()) {
                                syncScope.launch { hydrateProgressArtwork(needsArtwork) }
                            }
                        }
                }
            }

    override val continueWatching: Flow<List<WatchProgress>>
        get() = allProgress.map { list -> list.filter { it.isInProgress() } }

    override fun getProgress(contentId: String): Flow<WatchProgress?> {
        return useTraktProgressFlow()
            .flatMapLatest { useTraktProgress ->
                if (useTraktProgress) {
                    traktProgressService.observeAllProgress().map { items ->
                        items
                            .filter { it.contentId == contentId }
                            .maxByOrNull { it.lastWatched }
                    }
                } else {
                    watchProgressPreferences.getProgress(contentId)
                }
            }
    }

    override fun getEpisodeProgress(contentId: String, season: Int, episode: Int): Flow<WatchProgress?> {
        return useTraktProgressFlow()
            .flatMapLatest { useTraktProgress ->
                if (useTraktProgress) {
                    // Playback asks with the episode's id; Trakt rows are filed under the show.
                    val showId = seriesContentId(contentId)
                    traktProgressService.observeAllProgress().map { items ->
                        items.firstOrNull {
                            (it.contentId == contentId || it.contentId == showId) && it.season == season && it.episode == episode
                        }
                    }
                } else {
                    watchProgressPreferences.getEpisodeProgress(contentId, season, episode)
                }
            }
    }

    override fun getAllEpisodeProgress(contentId: String): Flow<Map<Pair<Int, Int>, WatchProgress>> {
        return useTraktProgressFlow()
            .flatMapLatest { useTraktProgress ->
                if (useTraktProgress) {
                    combine(
                        traktProgressService.observeEpisodeProgress(contentId)
                            .onStart { emit(emptyMap()) },
                        allProgress.map { items ->
                            items.filter { it.contentId == contentId && it.season != null && it.episode != null }
                        }
                    ) { remoteMap, liveEpisodes ->
                        val merged = remoteMap.toMutableMap()
                        liveEpisodes.forEach { episodeProgress ->
                            val seasonNum = episodeProgress.season ?: return@forEach
                            val episodeNum = episodeProgress.episode ?: return@forEach
                            merged[seasonNum to episodeNum] = episodeProgress
                        }
                        merged
                    }.distinctUntilChanged()
                } else {
                    watchProgressPreferences.getAllEpisodeProgress(contentId)
                }
            }
    }

    override fun getAiredEpisodeOrder(contentId: String): Flow<List<Pair<Int, Int>>> {
        return useTraktProgressFlow()
            .flatMapLatest { useTraktProgress ->
                if (useTraktProgress) {
                    traktProgressService.observeAiredEpisodes(contentId)
                } else {
                    // SlugYard/local mode: resolve episode order from the primary addon's meta
                    // episode list so next-up can advance without Trakt. Fail-open when unknown.
                    flow {
                        val showId = StreamMergeUtils.deriveInlineMetaId(contentId).ifBlank { contentId }
                        emit(
                            fetchContentMetadata(contentId = showId, contentType = "series")
                                ?.episodes
                                ?.filterValues { PlayerNextEpisodeRules.hasEpisodeAired(it.released) }
                                ?.keys
                                ?.let(::seasonLocalEpisodeOrder)
                                .orEmpty(),
                        )
                    }
                }
            }
            .distinctUntilChanged()
    }

    override fun observeNextUpSeeds(): Flow<List<WatchProgress>> {
        return useTraktProgressFlow()
            .flatMapLatest { useTraktProgress ->
                if (useTraktProgress) {
                    combine(
                        traktProgressService.observeWatchedShowSeeds(),
                        traktProgressService.observeAllProgress()
                            .map { items ->
                                val nowMs = System.currentTimeMillis()
                                items.filter { progress ->
                                    isOptimisticNextUpSeedCandidate(progress, nowMs) ||
                                        progress.source == WatchProgress.SOURCE_TRAKT_HISTORY
                                }
                            }
                            .onStart { emit(emptyList()) },
                        layoutPreferenceDataStore.nextUpFromFurthestEpisode
                    ) { canonicalSeeds, optimisticSeeds, useFurthest ->
                        mergeNextUpSeeds(canonicalSeeds, optimisticSeeds, useFurthest)
                    }
                } else {
                    // Use watched items (fully synced with pagination) to build seeds
                    // instead of watch progress (limited to 1000 entries).
                    combine(
                        watchedItemsPreferences.allItems,
                        layoutPreferenceDataStore.nextUpFromFurthestEpisode
                    ) { items, useFurthest ->
                        items
                            .filter { item ->
                                (item.contentType.equals("series", ignoreCase = true) ||
                                    item.contentType.equals("tv", ignoreCase = true)) &&
                                    item.season != null &&
                                    item.episode != null &&
                                    item.season != 0 &&
                                    !isMalformedNextUpSeedContentId(item.contentId)
                            }
                            .groupBy { StreamMergeUtils.deriveInlineMetaId(it.contentId) }
                            .mapNotNull { (showId, episodes) ->
                                if (showId.isBlank()) return@mapNotNull null
                                val latest = episodes.maxWithOrNull(
                                    if (useFurthest) {
                                        compareBy<WatchedItem> { it.season ?: 0 }
                                            .thenBy { it.episode ?: 0 }
                                            .thenBy { it.watchedAt }
                                    } else {
                                        compareBy<WatchedItem> { it.watchedAt }
                                            .thenBy { it.season ?: 0 }
                                            .thenBy { it.episode ?: 0 }
                                    }
                                ) ?: return@mapNotNull null
                                WatchProgress(
                                    contentId = showId,
                                    contentType = latest.contentType,
                                    name = latest.title,
                                    poster = null,
                                    backdrop = null,
                                    logo = null,
                                    videoId = latest.contentId,
                                    season = latest.season,
                                    episode = latest.episode,
                                    episodeTitle = null,
                                    position = 1L,
                                    duration = 1L,
                                    lastWatched = latest.watchedAt,
                                    progressPercent = 100f
                                )
                            }
                    }.flowOn(Dispatchers.Default)
                }
            }
            .distinctUntilChanged()
    }

    internal fun isOptimisticNextUpSeedCandidate(
        progress: WatchProgress,
        nowMs: Long
    ): Boolean {
        if (!progress.contentType.equals("series", ignoreCase = true)) return false
        if (!progress.isCompleted()) return false
        if (progress.source != WatchProgress.SOURCE_TRAKT_PLAYBACK) return false
        if (progress.season == null || progress.episode == null || progress.season == 0) return false
        val ageMs = nowMs - progress.lastWatched
        return ageMs in 0..OPTIMISTIC_NEXT_UP_SEED_WINDOW_MS
    }

    internal fun mergeNextUpSeeds(
        canonicalSeeds: List<WatchProgress>,
        optimisticSeeds: List<WatchProgress>,
        useFurthest: Boolean
    ): List<WatchProgress> {
        val merged = linkedMapOf<String, WatchProgress>()
        canonicalSeeds.forEach { seed ->
            merged[nextUpSeedKey(seed)] = seed
        }
        optimisticSeeds.forEach { seed ->
            val key = nextUpSeedKey(seed)
            val existing = merged[key]
            if (existing == null || shouldReplaceNextUpSeed(existing, seed, useFurthest)) {
                merged[key] = seed
            }
        }
        return merged.values.sortedByDescending { it.lastWatched }
    }

    internal fun isMalformedNextUpSeedContentId(contentId: String?): Boolean {
        val trimmed = contentId?.trim().orEmpty()
        if (trimmed.isEmpty()) return true
        val lowered = trimmed.lowercase()
        return lowered == "tmdb" ||
            lowered == "imdb" ||
            lowered == "trakt" ||
            lowered == "tmdb:" ||
            lowered == "imdb:" ||
            lowered == "trakt:"
    }

    internal fun nextUpSeedKey(progress: WatchProgress): String {
        return progress.traktShowId?.let { "trakt_show:$it" }
            ?: progress.contentId.trim()
    }

    internal fun shouldReplaceNextUpSeed(
        existing: WatchProgress,
        candidate: WatchProgress,
        useFurthest: Boolean
    ): Boolean {
        if (!useFurthest) {
            return candidate.lastWatched >= existing.lastWatched
        }
        val candidateSeason = candidate.season ?: -1
        val candidateEpisode = candidate.episode ?: -1
        val existingSeason = existing.season ?: -1
        val existingEpisode = existing.episode ?: -1
        return candidateSeason > existingSeason ||
            (
                candidateSeason == existingSeason &&
                    (
                        candidateEpisode > existingEpisode ||
                            (
                                candidateEpisode == existingEpisode &&
                                    candidate.lastWatched >= existing.lastWatched
                                )
                        )
                )
    }

    override fun observeOptimisticContinueWatchingUpdates(): Flow<WatchProgress> {
        return optimisticContinueWatchingUpdates
    }

    override suspend fun remapEpisodeSeed(progress: WatchProgress): WatchProgress {
        val s = progress.season ?: return progress
        val e = progress.episode ?: return progress
        return traktProgressService.remapEpisodeSeedToAddon(
            contentId = progress.contentId,
            contentType = progress.contentType,
            season = s,
            episode = e,
            episodeTitle = progress.episodeTitle
        )?.let { remapped ->
            progress.copy(
                season = remapped.season,
                episode = remapped.episode,
                videoId = remapped.videoId ?: progress.videoId
            )
        } ?: progress
    }

    @OptIn(FlowPreview::class)
    override fun observeWatchedMovieIds(): Flow<Set<String>> {
        return useTraktProgressFlow()
            .flatMapLatest { useTraktProgress ->
                if (useTraktProgress) {
                    traktProgressService.observeAllWatchedMovieIds()
                } else {
                    combine(
                        watchProgressPreferences.allProgress,
                        watchedItemsPreferences.allItems
                    ) { progressList, watchedItems ->
                        val completedIds = mutableSetOf<String>()
                        val replayingIds = mutableSetOf<String>()
                        for (progress in progressList) {
                            if (progress.isCompleted()) {
                                completedIds.add(progress.contentId)
                            } else if (progress.position > 0L ||
                                progress.progressPercent?.let { it > 0f } == true
                            ) {
                                replayingIds.add(progress.contentId)
                            }
                        }
                        val watchedItemIds = watchedItems
                            .filter { it.season == null && it.episode == null }
                            .map { it.contentId }
                            .toSet()
                        (completedIds + watchedItemIds) - replayingIds
                    }.debounce(500)
                }
            }
            .distinctUntilChanged()
    }

    /**
     * Returns per-show watched episodes from the active source.
     * For Trakt: merges /sync/watched/shows with local watchedItemsPreferences
     * (which may contain episodes marked locally but not yet synced to Trakt).
     * For Trakt Sync: from watchedItemsPreferences.
     */
    override suspend fun getWatchedShowEpisodes(): Map<String, Set<Pair<Int, Int>>> {
        fun Map<String, Set<Pair<Int, Int>>>.keyedByShow(): Map<String, Set<Pair<Int, Int>>> =
            entries
                .groupBy({ seriesContentId(it.key) }, { it.value })
                .mapValues { (_, sets) -> sets.flatten().toSet() }

        return if (shouldUseTraktProgress()) {
            val traktEpisodes = traktProgressService.getWatchedShowEpisodes().keyedByShow()
            val localEpisodes = watchedItemsPreferences.allItems.first()
                .filter { it.season != null && it.episode != null }
                .filter { it.contentType.equals("series", ignoreCase = true) || it.contentType.equals("tv", ignoreCase = true) }
                .groupBy { seriesContentId(it.contentId) }
                .mapValues { (_, items) ->
                    items.map { it.season!! to it.episode!! }.toSet()
                }
            // Merge: union of episodes from both sources per content ID
            val merged = traktEpisodes.toMutableMap()
            for ((contentId, episodes) in localEpisodes) {
                merged[contentId] = (merged[contentId] ?: emptySet()) + episodes
            }
            merged
        } else {
            watchedItemsPreferences.allItems.first()
                .filter { it.season != null && it.episode != null }
                .groupBy { seriesContentId(it.contentId) }
                .mapValues { (_, items) ->
                    items.map { it.season!! to it.episode!! }.toSet()
                }
        }
    }

    override suspend fun getShowIdSiblings(): Map<String, Set<String>> {
        return if (shouldUseTraktProgress()) {
            traktProgressService.getShowIdSiblings()
        } else {
            emptyMap()
        }
    }

    override fun isWatched(contentId: String, videoId: String?, season: Int?, episode: Int?): Flow<Boolean> {
        return useTraktProgressFlow()
            .flatMapLatest { useTraktProgress ->
                if (!useTraktProgress) {
                    val progressFlow = if (season != null && episode != null) {
                        watchProgressPreferences.getEpisodeProgress(contentId, season, episode)
                    } else {
                        watchProgressPreferences.getProgress(contentId)
                    }
                    return@flatMapLatest combine(
                        progressFlow,
                        watchedItemsPreferences.isWatched(contentId, season, episode)
                    ) { progressEntry, itemWatched ->
                        val hasStartedReplay = progressEntry?.let { entry ->
                            !entry.isCompleted() &&
                                (entry.position > 0L || entry.progressPercent?.let { it > 0f } == true)
                        } == true

                        if (hasStartedReplay) {
                            false
                        } else {
                            (progressEntry?.isCompleted() == true) || itemWatched
                        }
                    }
                }

                if (season != null && episode != null) {
                    traktProgressService.observeEpisodeProgress(contentId)
                        .map { progressMap ->
                            progressMap[season to episode]?.isCompleted() == true
                        }
                        .distinctUntilChanged()
                } else {
                    traktProgressService.observeMovieWatched(contentId, videoId)
                }
            }
    }

    override suspend fun saveProgress(progress: WatchProgress, syncRemote: Boolean) {
        // Clear any CW dismiss keys for this series so it reappears in Continue Watching.
        if (progress.contentType.equals("series", ignoreCase = true) ||
            progress.contentType.equals("tv", ignoreCase = true)) {
            traktSettingsDataStore.removeDismissedNextUpKeysForContent(progress.contentId)
        }
        // Capture profile ID now so async operations target the correct profile.
        val profileId = profileManager.activeProfileId.value
        if (shouldUseTraktProgress()) {
            // For periodic in-playback saves (syncRemote=false), only update the
            // local optimistic state without triggering a full remote refresh cycle.
            // This prevents Trakt API calls every 10s which cause CPU load and stutters.
            if (syncRemote) {
                traktProgressService.applyOptimisticProgress(progress)
            } else {
                traktProgressService.updateOptimisticProgressQuietly(progress)
            }
            watchProgressPreferences.saveProgress(progress, profileId = profileId)
            if (progress.isCompleted()) {
                val watchedItem = progress.toWatchedItem()
                watchedItemsPreferences.markAsWatched(watchedItem, profileId = profileId)
                mirrorLibraryWatched(progress, watched = true)
            }
            return
        }
        watchProgressPreferences.saveProgress(progress, profileId = profileId)

        if (progress.isCompleted()) {
            val watchedItem = progress.toWatchedItem()
            watchedItemsPreferences.markAsWatched(watchedItem, profileId = profileId)
            mirrorLibraryWatched(progress, watched = true)
        }
    }

    override suspend fun saveProgressBatch(progressList: List<WatchProgress>, syncRemote: Boolean) {
        if (progressList.isEmpty()) return
        val profileId = profileManager.activeProfileId.value
        if (shouldUseTraktProgress()) {
            if (syncRemote) {
                progressList.forEach { progress ->
                    traktProgressService.applyOptimisticProgress(progress)
                }
            }
            watchProgressPreferences.saveProgressBatch(progressList, profileId = profileId)
            return
        }

        watchProgressPreferences.saveProgressBatch(progressList, profileId = profileId)

        val completedWatchedItems = progressList
            .filter { it.isCompleted() }
            .map { progress -> progress.toWatchedItem() }
        if (completedWatchedItems.isNotEmpty()) {
            watchedItemsPreferences.markAsWatchedBatch(completedWatchedItems, profileId = profileId)
            progressList.filter { it.isCompleted() }.forEach { mirrorLibraryWatched(it, watched = true) }
        }
    }

    override suspend fun removeProgress(contentId: String, season: Int?, episode: Int?) {
        val profileId = profileManager.activeProfileId.value
        val useTraktProgress = shouldUseTraktProgress()
        val hasEffectiveTraktConnection = hasEffectiveTraktConnection()
        if (hasEffectiveTraktConnection) {
            traktProgressService.applyOptimisticRemoval(contentId, season, episode)
            traktProgressService.removeProgress(contentId, season, episode)
        }
        watchProgressPreferences.removeProgress(contentId, season, episode)
    }

    override suspend fun removeFromHistory(contentId: String, videoId: String?, season: Int?, episode: Int?) {
        val profileId = profileManager.activeProfileId.value
        if (hasEffectiveTraktConnection()) {
            traktProgressService.removeFromHistory(contentId, videoId, season, episode)
        }
        watchProgressPreferences.removeProgress(contentId, season, episode)
        watchedItemsPreferences.unmarkAsWatched(contentId, season, episode, profileId = profileId)
        val unmarkId = videoId?.takeIf { it.isNotBlank() } ?: contentId
        runCatching {
            libraryWatchRepository.setWatched(
                id = unmarkId,
                watched = false,
                contentType = if (season != null && episode != null) "series" else "movie",
                title = unmarkId,
                season = season,
                episode = episode,
            )
        }.onFailure { error ->
            Log.w(TAG, "Failed to mirror unwatched into LibraryWatch id=$unmarkId", error)
        }
    }

    override suspend fun removeFromHistoryBatch(
        contentId: String,
        videoId: String?,
        episodes: List<Pair<Int, Int>>
    ) {
        if (episodes.isEmpty()) return
        val profileId = profileManager.activeProfileId.value
        val hasEffectiveTraktConnection = hasEffectiveTraktConnection()

        // Batch local removes (single DataStore transaction each)
        watchProgressPreferences.removeProgressBatch(contentId, episodes)
        watchedItemsPreferences.unmarkAsWatchedBatch(contentId, episodes, profileId = profileId)

        // Batch Trakt remove (single API call)
        if (hasEffectiveTraktConnection) {
            episodes.forEach { (season, episode) ->
                traktProgressService.applyOptimisticRemoval(contentId, season, episode)
            }
            runCatching {
                traktProgressService.removeSeasonFromHistoryBatch(contentId, episodes)
            }.onFailure { error ->
                Log.w(TAG, "Failed to batch remove from Trakt history", error)
            }
        }
    }

    override suspend fun markAsCompleted(progress: WatchProgress, syncRemoteToTrakt: Boolean) {
        // Capture the profile ID at event-time so all downstream operations
        // write to the correct profile's DataStore even if the user switches
        // profiles during an async gap (e.g. launch(NonCancellable) in the
        // player's saveWatchProgressInternal).
        val profileId = profileManager.activeProfileId.value

        // Clear any CW dismiss keys for this series so it reappears in Continue Watching.
        if (progress.contentType.equals("series", ignoreCase = true) ||
            progress.contentType.equals("tv", ignoreCase = true)) {
            traktSettingsDataStore.removeDismissedNextUpKeysForContent(progress.contentId)
        }
        val useTraktProgress = shouldUseTraktProgress()
        val hasEffectiveTraktConnection = hasEffectiveTraktConnection()
        if (useTraktProgress && hasEffectiveTraktConnection) {
            val now = System.currentTimeMillis()
            val duration = progress.duration.takeIf { it > 0L } ?: 1L
            val completed = progress.copy(
                position = duration,
                duration = duration,
                progressPercent = 100f,
                lastWatched = now
            )
            optimisticContinueWatchingUpdates.tryEmit(completed)
            traktProgressService.applyOptimisticProgress(completed)
            // Save to local stores first so data is available even if Trakt fails.
            watchProgressPreferences.markAsCompleted(progress, profileId = profileId)
            val watchedItem = progress.toWatchedItem(watchedAt = now)
            watchedItemsPreferences.markAsWatched(watchedItem, profileId = profileId)
            mirrorLibraryWatched(progress, watched = true)
            runCatching {
                if (syncRemoteToTrakt) {
                    traktProgressService.markAsWatched(
                        progress = completed,
                        title = completed.name.takeIf { it.isNotBlank() },
                        year = null
                    )
                }
            }.onFailure {
                traktProgressService.applyOptimisticRemoval(
                    contentId = completed.contentId,
                    season = completed.season,
                    episode = completed.episode
                )
                throw it
            }
            return
        }
        watchProgressPreferences.markAsCompleted(progress, profileId = profileId)
        val watchedItem = progress.toWatchedItem()
        watchedItemsPreferences.markAsWatched(watchedItem, profileId = profileId)
        mirrorLibraryWatched(progress, watched = true)
        if (hasEffectiveTraktConnection && syncRemoteToTrakt) {
            val now = System.currentTimeMillis()
            val duration = progress.duration.takeIf { it > 0L } ?: 1L
            val completed = progress.copy(
                position = duration,
                duration = duration,
                progressPercent = 100f,
                lastWatched = now
            )
            optimisticContinueWatchingUpdates.tryEmit(completed)
            runCatching {
                traktProgressService.markAsWatched(
                    progress = completed,
                    title = completed.name.takeIf { it.isNotBlank() },
                    year = null
                )
            }.onFailure { error ->
                Log.w(TAG, "Failed to mirror completed state to Trakt", error)
            }
        }
    }

    override suspend fun markAsCompletedBatch(progressList: List<WatchProgress>) {
        if (progressList.isEmpty()) return
        // Capture the profile ID at event-time so all downstream operations
        // write to the correct profile's DataStore even if the user switches
        // profiles during any asynchronous gap.
        val profileId = profileManager.activeProfileId.value
        val firstProgress = progressList.first()
        // Clear CW dismiss keys once for the series
        if (firstProgress.contentType.equals("series", ignoreCase = true) ||
            firstProgress.contentType.equals("tv", ignoreCase = true)) {
            traktSettingsDataStore.removeDismissedNextUpKeysForContent(firstProgress.contentId)
        }
        val useTraktProgress = shouldUseTraktProgress()
        val hasEffectiveTraktConnection = hasEffectiveTraktConnection()
        val now = System.currentTimeMillis()

        val completedList = progressList.map { progress ->
            val duration = progress.duration.takeIf { it > 0L } ?: 1L
            progress.copy(
                position = duration,
                duration = duration,
                progressPercent = 100f,
                lastWatched = now
            )
        }

        if (useTraktProgress && hasEffectiveTraktConnection) {
            // Trakt is primary — optimistic update + batch Trakt call + local save
            completedList.forEach {
                optimisticContinueWatchingUpdates.tryEmit(it)
                traktProgressService.applyOptimisticProgress(it)
            }
            runCatching {
                traktProgressService.markSeasonWatchedBatch(completedList)
            }.onFailure {
                completedList.forEach { ep ->
                    traktProgressService.applyOptimisticRemoval(ep.contentId, ep.season, ep.episode)
                }
                throw it
            }
            // Also save locally for offline access
            watchProgressPreferences.markAsCompletedBatch(progressList, profileId = profileId)
            val watchedItems = progressList.map { progress -> progress.toWatchedItem(watchedAt = now) }
            watchedItemsPreferences.markAsWatchedBatch(watchedItems, profileId = profileId)
            mirrorLibraryWatchedBatch(progressList, watched = true)
            return
        }

        // Trakt Sync is primary — batch local save first
        watchProgressPreferences.markAsCompletedBatch(progressList, profileId = profileId)
        val watchedItems = progressList.map { progress -> progress.toWatchedItem(watchedAt = now) }
        watchedItemsPreferences.markAsWatchedBatch(watchedItems, profileId = profileId)
        mirrorLibraryWatchedBatch(progressList, watched = true)

        // Mirror to Trakt if connected (same as single markAsCompleted)
        if (hasEffectiveTraktConnection) {
            completedList.forEach { optimisticContinueWatchingUpdates.tryEmit(it) }
            runCatching {
                traktProgressService.markSeasonWatchedBatch(completedList)
            }.onFailure { error ->
                Log.w(TAG, "Failed to mirror batch mark watched to Trakt", error)
            }
        }
    }

    private fun WatchProgress.toWatchedItem(watchedAt: Long = System.currentTimeMillis()): WatchedItem =
        WatchedItem(
            // Episode-shaped playback ids (tt…:S:E) must collapse to the show id so Details
            // completedEpisodeKeys(metadata.id) and Trakt show maps can find them.
            contentId = seriesContentId(contentId).ifBlank { contentId },
            contentType = contentType,
            title = name,
            season = season,
            episode = episode,
            watchedAt = watchedAt
        )

    /**
     * Details badges also read [LibraryWatchRepository.watchedIds] (manual marks).
     * Mirror playback completion so checkmarks appear without a full Details reload.
     */
    private suspend fun mirrorLibraryWatched(progress: WatchProgress, watched: Boolean) =
        mirrorLibraryWatchedBatch(listOf(progress), watched)

    /** One LibraryWatch write + one sync request for the whole list (see setWatchedBatch). */
    private suspend fun mirrorLibraryWatchedBatch(progressList: List<WatchProgress>, watched: Boolean) {
        if (progressList.isEmpty()) return
        val marks = progressList.map { progress ->
            val season = progress.season
            val episode = progress.episode
            val isSeriesEpisode = (progress.contentType.equals("series", ignoreCase = true) ||
                progress.contentType.equals("tv", ignoreCase = true)) &&
                season != null &&
                episode != null
            val id = when {
                progress.videoId.isNotBlank() -> progress.videoId
                isSeriesEpisode -> {
                    val showId = seriesContentId(progress.contentId).ifBlank { progress.contentId }
                    "$showId:$season:$episode"
                }
                else -> progress.contentId
            }
            WatchedMark(
                id = id,
                contentType = progress.contentType,
                title = progress.name,
                season = season,
                episode = episode,
            )
        }
        runCatching {
            libraryWatchRepository.setWatchedBatch(marks, watched)
        }.onFailure { error ->
            Log.w(TAG, "Failed to mirror watched=$watched into LibraryWatch count=${marks.size}", error)
        }
    }

    override suspend fun clearAll() {
        if (shouldUseTraktProgress()) {
            traktProgressService.clearOptimistic()
            watchProgressPreferences.clearAllPreservingNonTraktIds { contentId ->
                !isTraktCompatibleId(contentId)
            }
            return
        }
        watchProgressPreferences.clearAll()
    }

    override fun isDroppedShow(contentId: String): Boolean {
        return traktProgressService.isShowHiddenFromProgress(contentId)
    }

    override suspend fun isTraktProgressActive(): Boolean = shouldUseTraktProgress()

    private suspend fun hydrateProgressArtwork(items: List<WatchProgress>) {
        items.take(10).forEach { progress ->
            hydratedProgressIds.add(progress.contentId)
            runCatching {
                val metadata = fetchContentMetadata(
                    contentId = progress.contentId,
                    contentType = progress.contentType
                ) ?: return@runCatching
                val episodeRuntimeMs = if (progress.season != null && progress.episode != null)
                    metadata.episodes[progress.season to progress.episode]?.runtimeMs ?: 0L
                else 0L
                val durationMs = progress.duration.takeIf { it > 0 }
                    ?: episodeRuntimeMs.takeIf { it > 0 }
                    ?: metadata.runtimeMs

                // Prefer TMDB artwork when enriching progress (and when addon art is missing).
                var backdropToSave = progress.backdrop ?: metadata.backdrop
                var posterToSave = progress.poster ?: metadata.poster
                val imdbLookupId = progress.contentId.substringBefore(':').trim()
                    .takeIf { it.startsWith("tt", ignoreCase = true) }
                if (imdbLookupId != null && (backdropToSave == null || posterToSave == null)) {
                    val tmdbImages = tmdbService.fetchImdbImages(imdbLookupId, progress.contentType)
                    backdropToSave = backdropToSave ?: tmdbImages?.backdropUrl
                    posterToSave = posterToSave ?: tmdbImages?.posterUrl
                }

                val hasNewData = posterToSave != null || backdropToSave != null
                    || metadata.logo != null || durationMs > 0
                if (hasNewData) {
                    watchProgressPreferences.saveProgress(
                        progress.copy(
                            poster = posterToSave,
                            backdrop = backdropToSave,
                            logo = progress.logo ?: metadata.logo,
                            name = progress.name.takeIf { it.isNotBlank() && it != progress.contentId }
                                ?: metadata.name ?: progress.name,
                            duration = if (durationMs > 0) durationMs else progress.duration
                        )
                    )
                }
            }.onFailure { Log.w(TAG, "Progress artwork hydration failed for ${progress.contentId}", it) }
        }
    }

    private fun parseRuntimeToMs(raw: String?): Long {
        val minutes = raw?.trim()?.toLongOrNull() ?: return 0L
        return minutes * 60_000L
    }

    internal fun progressKey(progress: WatchProgress): String {
        return if (progress.season != null && progress.episode != null) {
            "${progress.contentId}_s${progress.season}e${progress.episode}"
        } else {
            progress.contentId
        }
    }

}