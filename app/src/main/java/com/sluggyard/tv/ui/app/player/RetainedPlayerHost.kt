package com.sluggyard.tv.ui.app.player

import android.util.Log
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.zIndex
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.navigation.NavBackStackEntry
import com.sluggyard.tv.ui.util.languageCodeToName
import com.sluggyard.tv.core.streamresolution.DebridService
import com.sluggyard.tv.core.streamresolution.ManualResolutionResult
import com.sluggyard.tv.core.streamresolution.ManualStreamResolutionCoordinator
import com.sluggyard.tv.core.streamresolution.ManualStreamSelection
import com.sluggyard.tv.ui.app.streams.toManualSelection
import com.sluggyard.tv.core.streamresolution.PlaybackHandoff
import com.sluggyard.tv.core.streamresolution.ResolvedPlaybackSource
import com.sluggyard.tv.domain.model.Video
import com.sluggyard.tv.ui.app.details.DetailsDataSource
import com.sluggyard.tv.ui.screens.player.PlayerNextEpisodeRules
import com.sluggyard.tv.ui.app.details.DetailsEpisode
import com.sluggyard.tv.ui.app.details.DetailsLoadResult
import com.sluggyard.tv.ui.app.data.PlaybackCheckpoint
import com.sluggyard.tv.ui.app.data.PlaybackProgressRepository
import com.sluggyard.tv.core.streams.StreamBadgeRules
import com.sluggyard.tv.ui.app.episodeLabel
import com.sluggyard.tv.ui.app.streams.StreamBadgeApplicator
import com.sluggyard.tv.ui.app.streams.StreamGroup
import com.sluggyard.tv.ui.app.streams.StreamGroupState
import com.sluggyard.tv.ui.app.streams.StreamsDataSource
import com.sluggyard.tv.ui.app.streams.SubtitleDataSource
import com.sluggyard.tv.ui.app.streams.SubtitleGroupState
import com.sluggyard.tv.ui.app.streams.SubtitleVideoInfo
import com.sluggyard.tv.core.player.OpenSubtitlesHasher
import com.sluggyard.tv.ui.app.streams.stremioSubtitleLookupId
import com.sluggyard.tv.ui.app.streams.DigitalReleaseLookup
import com.sluggyard.tv.ui.app.streams.StreamLinkFilterPolicy
import com.sluggyard.tv.ui.app.streams.StreamLinkFilterSettings
import com.sluggyard.tv.ui.app.streams.selectAutoPlayCandidate
import com.sluggyard.tv.domain.model.Subtitle
import com.sluggyard.tv.ui.screens.player.PlayerEvent
import com.sluggyard.tv.ui.screens.player.PlayerScreen
import com.sluggyard.tv.ui.screens.player.PlayerControlActions
import com.sluggyard.tv.ui.screens.player.PlayerSystemActions
import com.sluggyard.tv.ui.screens.player.PlayerViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

// First periodic checkpoint lands at ~10s so a short sample still reaches Continue Watching,
// matching WatchStatePolicy.STARTED_MIN_POSITION_MS.
private const val CHECKPOINT_DISTANCE_MS = 10_000L
private const val CHECKPOINT_POLL_INTERVAL_MS = 5_000L
// Hard cap for next-episode stream discovery, matching the legacy player path's
// NEXT_EPISODE_SEARCH_HARD_CAP_MS contract. A hung provider must not leave the
// next-episode coroutine waiting indefinitely.
private const val NEXT_EPISODE_SEARCH_HARD_CAP_MS = 120_000L
// A subtitle sweep must never leave the overlay on an endless spinner; bounded
// fanout per addon plus this ceiling keeps the whole search under ~20s.
private const val MAX_NEXT_EPISODE_SOURCE_ATTEMPTS = 4
/** Dead sources replaced per title before the error is shown. */
private const val MAX_SOURCE_RECOVERIES = 3
private const val SOURCE_RECOVERY_SEARCH_MS = 12_000L
private const val SUBTITLE_SEARCH_TIMEOUT_MS = 20_000L
// One hasher connection is allowed 8s. A 6s cap cancelled that attempt and the
// null result was stored as the file identity, so OpenSubtitles never saw a hash.
private const val SUBTITLE_HASH_TIMEOUT_MS = 20_000L
private const val REWRITE_SUBTITLE_DIAGNOSTIC_TAG = "SubtitleDiag"

private data class ActivePlaybackContext(
    val contentId: String,
    val contentType: String,
    val title: String,
    val posterUrl: String?,
    val season: Int?,
    val episode: Int?,
    val episodeTitle: String?,
    val addonId: String?,
    val parentId: String?,
    val parentType: String?,
)

/**
 * A one-way observer around the owner-retained playback component. It writes small, throttled
 * checkpoints only; it neither configures Media3/mpv nor participates in stream selection.
 */
@Composable
fun RetainedPlayerHost(
    entry: NavBackStackEntry,
    initialSource: ResolvedPlaybackSource,
    progressRepository: PlaybackProgressRepository,
    streamsDataSource: StreamsDataSource,
    subtitleDataSource: SubtitleDataSource,
    detailsDataSource: DetailsDataSource,
    manualResolution: ManualStreamResolutionCoordinator,
    configuredDebrid: suspend () -> DebridService?,
    digitalReleaseLookup: DigitalReleaseLookup? = null,
    streamBadgeRules: StreamBadgeRules = StreamBadgeRules(),
    linkFilters: StreamLinkFilterSettings = StreamLinkFilterSettings(),
    onBack: () -> Unit,
) {
    val viewModel: PlayerViewModel = hiltViewModel()
    // Must configure before PlayerScreen's startInitialPlayback LaunchedEffect runs — doing this
    // only inside LaunchedEffect races and can start with an empty stream URL.
    viewModel.configureLaunch(initialSource)
    viewModel.enableSubtitleMode()
    // Read only from effects and callbacks: reading it while composing would redraw the whole
    // player, hidden panels included, on every progress tick.
    val latestTimeline by viewModel.playbackTimeline.collectAsState()
    val appContext = androidx.compose.ui.platform.LocalContext.current.applicationContext
    DisposableEffect(Unit) {
        com.sluggyard.tv.core.player.PlaybackActivity.playing = true
        onDispose { com.sluggyard.tv.core.player.PlaybackActivity.playing = false }
    }
    // Artwork from browsing is dead weight during a film; give that memory to the video buffer.
    LaunchedEffect(Unit) {
        coil3.SingletonImageLoader.get(appContext).memoryCache?.let { it.trimToSize(it.maxSize / 4) }
    }
    val playerState by viewModel.uiState.collectAsState()
    val initialContentId = entry.arguments?.getString("contentId").orEmpty()
        .ifBlank { entry.arguments?.getString("videoId").orEmpty() }
    val initialContentType = entry.arguments?.getString("contentType").orEmpty().ifBlank { "movie" }
    val initialTitle = entry.arguments?.getString("contentName").orEmpty()
        .ifBlank { entry.arguments?.getString("title").orEmpty() }
        .ifBlank { playerState.title }
    val initialPosterUrl = entry.arguments?.getString("posterUrl").orEmpty().ifBlank { null }
    val initialSeason = entry.arguments?.getString("season")?.toIntOrNull()
    val initialEpisode = entry.arguments?.getString("episode")?.toIntOrNull()
    val initialAddonId = entry.arguments?.getString("addonId").orEmpty().ifBlank { null }
    val initialParentId = entry.arguments?.getString("parentId").orEmpty().ifBlank { null }
    val initialParentType = entry.arguments?.getString("parentType").orEmpty().ifBlank { null }
    var activeContext by remember(initialContentId, initialSeason, initialEpisode) {
        mutableStateOf(
            ActivePlaybackContext(
                initialContentId,
                initialContentType,
                initialTitle,
                initialPosterUrl,
                initialSeason,
                initialEpisode,
                null,
                initialAddonId,
                initialParentId,
                initialParentType,
            ),
        )
    }
    val contentId = activeContext.contentId
    val contentType = activeContext.contentType
    val title = activeContext.title
    val posterUrl = activeContext.posterUrl.orEmpty()
    val season = activeContext.season
    val episode = activeContext.episode
    val addonId = activeContext.addonId
    val parentId = activeContext.parentId
    val parentType = activeContext.parentType
    var subtitleSearchNonce by remember(contentId, season, episode) { mutableIntStateOf(0) }
    /** null = search all languages; otherwise the ISO code to scope the search to. */
    var subtitleSearchLang by remember(contentId, season, episode) { mutableStateOf<String?>(null) }
    DisposableEffect(viewModel, contentId, season, episode) {
        viewModel.setRewriteSubtitleSearchHandler {
            viewModel.beginRewriteSubtitleSearch()
            subtitleSearchNonce++
        }
        viewModel.setRewriteSubtitleLanguageHandler { language ->
            subtitleSearchLang = language
            subtitleSearchNonce++
        }
        onDispose {
            viewModel.setRewriteSubtitleSearchHandler(null)
            viewModel.setRewriteSubtitleLanguageHandler(null)
        }
    }
    val latestContext by rememberUpdatedState(activeContext)
    val latestStreamBadgeRules by rememberUpdatedState(streamBadgeRules)
    val latestLinkFilters by rememberUpdatedState(linkFilters)
    var lastSavedPositionMs by remember(contentId, season, episode) { mutableLongStateOf(0L) }
    val latestTitle by rememberUpdatedState(title)
    val latestPosterUrl by rememberUpdatedState(posterUrl)
    val scope = rememberCoroutineScope()
    var checkpointSavedOnExit by remember { mutableStateOf(false) }
    var secondaryState by remember(contentId, season, episode) {
        mutableStateOf(PlayerSecondaryState(title = title, contentType = contentType))
    }
    var secondaryJob by remember(contentId, season, episode) { mutableStateOf<Job?>(null) }
    var sourceResolveJob by remember(contentId, season, episode) { mutableStateOf<Job?>(null) }
    var episodeHandoffPreparing by remember { mutableStateOf(false) }
    var episodeHandoffTitle by remember { mutableStateOf("") }
    var episodeHandoffArtUrl by remember { mutableStateOf<String?>(null) }

    // Hand off prepare chrome to PlayerSystemOverlay once the player owns loading.
    LaunchedEffect(episodeHandoffPreparing, playerState.showLoadingOverlay, playerState.error) {
        if (!episodeHandoffPreparing) return@LaunchedEffect
        if (playerState.error != null || playerState.showLoadingOverlay) {
            episodeHandoffPreparing = false
        }
    }

    // Re-apply when the default pack finishes installing after sources already loaded.
    LaunchedEffect(streamBadgeRules) {
        val groups = secondaryState.sourceGroups
        if (groups.isEmpty()) return@LaunchedEffect
        secondaryState = secondaryState.copy(
            sourceGroups = StreamBadgeApplicator.apply(groups, streamBadgeRules),
        )
    }

    // Hashing reads ~128 KB from the stream; do it once per source, not per language search.
    // The file actually playing: source switches and next-episode handoffs replace it while
    // initialSource stays the launch value, so hashing initialSource sent the wrong file's identity.
    var playingSource by remember(initialSource.url) { mutableStateOf(initialSource) }
    var subtitleVideoInfo by remember(playingSource.url) { mutableStateOf<SubtitleVideoInfo?>(null) }

    LaunchedEffect(contentId, contentType, season, episode, subtitleSearchNonce, subtitleSearchLang, playingSource.url) {
        viewModel.setAddonSubtitles(emptyList(), stillLoading = true)
        if (subtitleVideoInfo == null) {
            // Without the file hash/size, OpenSubtitles can only return generic IMDB-wide rows
            // (often cut for other releases), which is why synced subtitles were so rare.
            val hashed = withTimeoutOrNull(SUBTITLE_HASH_TIMEOUT_MS) {
                runCatching { OpenSubtitlesHasher.compute(playingSource.url, playingSource.requestHeaders) }.getOrNull()
            }
            val knownHash = hashed?.hash ?: playingSource.videoHash?.takeIf { it.isNotBlank() }
            // A timed-out or rejected hash is not an identity. Storing it skipped every
            // later search for this URL, so the addon only got the IMDB id.
            if (knownHash != null) {
                subtitleVideoInfo = SubtitleVideoInfo(
                    hash = knownHash,
                    sizeBytes = hashed?.fileSize ?: playingSource.videoSizeBytes,
                    filename = playingSource.filename,
                )
            }
            Log.d(
                REWRITE_SUBTITLE_DIAGNOSTIC_TAG,
                "video identity hash=${subtitleVideoInfo?.hash} size=${subtitleVideoInfo?.sizeBytes} " +
                    "file='${subtitleVideoInfo?.filename?.take(80)}' computed=${hashed != null}",
            )
        }
        val lookupId = stremioSubtitleLookupId(
            contentType = contentType,
            contentId = contentId,
            season = season,
            episode = episode,
        )
        val preferred = playerState.subtitleStyle.preferredLanguage.takeUnless { it.isBlank() || it == "none" }
        val scopedLangs = listOfNotNull(subtitleSearchLang ?: preferred)

        // Whatever has arrived counts, even if another source never answers.
        var arrived = emptyList<Subtitle>()

        suspend fun runSearch(langs: List<String>?): Pair<List<Subtitle>, Boolean> {
            var tracksOut = emptyList<Subtitle>()
            var finished = false
            subtitleDataSource.subtitleGroups(contentType, lookupId, langs = langs, video = subtitleVideoInfo).collect { groups ->
                val stillLoading = groups.any { it.state is SubtitleGroupState.Loading }
                val tracks = groups.flatMap { group ->
                        (group.state as? SubtitleGroupState.Content)?.tracks.orEmpty().map { track ->
                            Subtitle(
                                id = "rewrite:${group.addonId}:${track.id}",
                                url = track.url,
                                lang = track.language.orEmpty().ifBlank { "und" },
                                addonName = group.addonName,
                                addonLogo = null,
                                format = track.format,
                                releaseName = track.releaseName,
                            )
                        }
                    }.distinctBy(Subtitle::id)
                tracksOut = tracks
                if (tracks.isNotEmpty()) arrived = tracks
                finished = !stillLoading
                Log.d(
                    REWRITE_SUBTITLE_DIAGNOSTIC_TAG,
                    "content=$lookupId langs=$langs season=$season episode=$episode groups=${groups.size} " +
                        "loading=$stillLoading " +
                        "tracks=${tracks.joinToString(" | ") { "${it.id}:${it.lang}:${it.format ?: "unknown"}" }}",
                )
                viewModel.setAddonSubtitles(tracks, stillLoading = stillLoading)
            }
            return tracksOut to finished
        }

        var scopedResult = withTimeoutOrNull(SUBTITLE_SEARCH_TIMEOUT_MS) { runSearch(scopedLangs) }
        if (arrived.isEmpty()) {
            // One dropped request is the usual reason for an empty answer; ask again before giving up.
            kotlinx.coroutines.delay(1_500)
            scopedResult = withTimeoutOrNull(SUBTITLE_SEARCH_TIMEOUT_MS) { runSearch(scopedLangs) }
        }
        var timedOut = scopedResult == null
        if (!timedOut && scopedResult!!.second) {
            // Scoped search finished but found nothing — the addon either ignored langs= or
            // has no rows in that language. Fall back once to a full (capped) fetch so the
            // sheet never goes dead-empty; the UI still shows the language context above.
            if (scopedResult.first.isEmpty() && scopedLangs.isNotEmpty()) {
                Log.w(
                    REWRITE_SUBTITLE_DIAGNOSTIC_TAG,
                    "scoped search empty for langs=$scopedLangs — falling back to all languages",
                )
                val fallback = withTimeoutOrNull(SUBTITLE_SEARCH_TIMEOUT_MS) { runSearch(null) }
                timedOut = fallback == null
                if (!timedOut && fallback!!.first.isEmpty()) {
                    viewModel.setAddonSubtitles(
                        emptyList(),
                        stillLoading = false,
                        error = "Nobody has uploaded ${languageCodeToName(scopedLangs.first())} subtitles for this one yet.",
                    )
                }
            }
        }
        if (timedOut) {
            viewModel.setAddonSubtitles(
                arrived,
                stillLoading = false,
                error = "The subtitle search took too long. Try again.".takeIf { arrived.isEmpty() },
            )
        }
    }

    // The player catalog fetch can return no videos even when Details has the
    // season list. Without a successor, the end-of-episode prompt never arms.
    LaunchedEffect(addonId, parentId, parentType, season, episode) {
        val addon = addonId ?: return@LaunchedEffect
        val parent = parentId ?: return@LaunchedEffect
        val type = parentType ?: return@LaunchedEffect
        if (!PlayerNextEpisodeRules.isSeriesLikeContentType(type)) return@LaunchedEffect
        if (season == null && episode == null) return@LaunchedEffect
        when (val result = detailsDataSource.load(addon, type, parent)) {
            is DetailsLoadResult.Ready -> {
                val videos = result.state.seasons.flatMap { seasonRow ->
                    seasonRow.episodes.map { episodeRow ->
                        Video(
                            id = episodeRow.id,
                            title = episodeRow.title,
                            released = episodeRow.released,
                            thumbnail = episodeRow.thumbnailUrl,
                            season = seasonRow.number,
                            episode = episodeRow.playbackEpisodeNumber(seasonRow.number),
                            overview = episodeRow.description,
                        )
                    }
                }
                viewModel.supplySeriesEpisodeList(videos)
            }
            is DetailsLoadResult.Unavailable -> Unit
        }
    }

    fun loadPlayerSources(
        requestType: String,
        requestId: String,
        panel: PlayerSecondaryPanel,
        forceRefresh: Boolean,
    ) {
        secondaryJob?.cancel()
        secondaryState = secondaryState.copy(
            panel = panel,
            sourceGroups = if (forceRefresh) emptyList() else secondaryState.sourceGroups,
            sourceLoading = true,
            resolvingSource = false,
            sourceError = null,
            selectedSourceAddon = if (forceRefresh) null else secondaryState.selectedSourceAddon,
            failedSourceIds = if (forceRefresh) emptySet() else secondaryState.failedSourceIds,
            preferredSubtitleLanguage = playerState.subtitleStyle.preferredLanguage,
            preferredAudioLayout = playerState.preferredAudioLayout,
        )
        secondaryJob = scope.launch {
            try {
                // Alongside, not before: the list must not wait for a release-date lookup.
                launch {
                    val status = digitalReleaseLookup?.movieStatus(contentId = requestId, contentType = requestType)
                    if (status != null) secondaryState = secondaryState.copy(digitalReleaseStatus = status)
                }
                val groups = streamsDataSource.streamGroups(
                    type = requestType,
                    id = requestId,
                    configuredDebrid = configuredDebrid(),
                )
                groups.collectLatest { next ->
                    // Badge regex packs must not run on main — that ANR'd Sources on Onn (~179% CPU).
                    val applied = withContext(Dispatchers.Default) {
                        val filtered = StreamLinkFilterPolicy.filterGroups(next, latestLinkFilters, title)
                        StreamBadgeApplicator.apply(filtered, latestStreamBadgeRules)
                    }
                    secondaryState = secondaryState.copy(
                        sourceGroups = applied,
                        sourceLoading = applied.isEmpty() || applied.all { it.state is StreamGroupState.Loading },
                    )
                }
                secondaryState = secondaryState.copy(sourceLoading = false)
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                secondaryState = secondaryState.copy(
                    sourceLoading = false,
                    sourceError = failure.message ?: "Sources could not be loaded",
                )
            }
        }
    }

    fun openSources() {
        // Choosing by hand beats the countdown to the next episode.
        if (playerState.postPlayMode != null) viewModel.onEvent(PlayerEvent.OnDismissNextEpisodeCard)
        val episodeName = activeContext.episodeTitle
            ?: playerState.currentEpisodeTitle?.takeIf { it.isNotBlank() }
        val seasonEpisodeLabel = episodeLabel(season, episode)
        val episodeSourceTitle = when {
            seasonEpisodeLabel != null && !episodeName.isNullOrBlank() ->
                "$seasonEpisodeLabel · $episodeName"
            seasonEpisodeLabel != null -> seasonEpisodeLabel
            !episodeName.isNullOrBlank() -> episodeName
            else -> null
        }
        secondaryState = secondaryState.copy(
            episodeSourceId = null,
            episodeSourceTitle = episodeSourceTitle,
            episodeSourceSeason = season,
            episodeSourceEpisode = episode,
            episodeSourceEpisodeTitle = episodeName,
        )
        loadPlayerSources(contentType, contentId, PlayerSecondaryPanel.SOURCES, forceRefresh = false)
    }

    fun openEpisodes() {
        if (playerState.postPlayMode != null) viewModel.onEvent(PlayerEvent.OnDismissNextEpisodeCard)
        secondaryJob?.cancel()
        secondaryState = secondaryState.copy(
            panel = PlayerSecondaryPanel.EPISODES,
            episodeLoading = true,
            episodeError = null,
        )
        secondaryJob = scope.launch {
            val addon = addonId
            val parent = parentId
            val type = parentType
            if (addon == null || parent == null || type == null) {
                secondaryState = secondaryState.copy(
                    episodeLoading = false,
                    episodeError = "Episodes are unavailable for this playback item",
                )
                return@launch
            }
            when (val result = detailsDataSource.load(addon, type, parent)) {
                is DetailsLoadResult.Ready -> {
                    val details = result.state
                    val seasons = details.seasons.map { it.number }
                    val selected = season?.takeIf { it in seasons } ?: seasons.firstOrNull()
                    secondaryState = secondaryState.copy(
                        episodeLoading = false,
                        seasons = seasons,
                        selectedSeason = selected,
                        episodes = details.seasons.firstOrNull { it.number == selected }?.episodes.orEmpty(),
                        episodeError = null,
                    )
                }
                is DetailsLoadResult.Unavailable -> secondaryState = secondaryState.copy(
                    episodeLoading = false,
                    episodeError = result.message,
                )
            }
        }
    }

    fun selectEpisodeSeason(selectedSeason: Int) {
        secondaryState = secondaryState.copy(
            selectedSeason = selectedSeason,
            episodes = emptyList(),
            episodeLoading = true,
            episodeError = null,
        )
        val addon = addonId
        val parent = parentId
        val type = parentType
        if (addon == null || parent == null || type == null) return
        secondaryJob?.cancel()
        secondaryJob = scope.launch {
            when (val result = detailsDataSource.load(addon, type, parent)) {
                is DetailsLoadResult.Ready -> secondaryState = secondaryState.copy(
                    episodeLoading = false,
                    episodes = result.state.seasons.firstOrNull { it.number == selectedSeason }?.episodes.orEmpty(),
                )
                is DetailsLoadResult.Unavailable -> secondaryState = secondaryState.copy(
                    episodeLoading = false,
                    episodeError = result.message,
                )
            }
        }
    }

    lateinit var selectSource: (
        com.sluggyard.tv.ui.app.streams.StreamCandidate,
        Boolean,
    ) -> Unit

    fun selectEpisode(selectedSeason: Int, selectedEpisode: DetailsEpisode) {
        // Same full-bleed prepare chrome as outside-player auto-pick (BuildingPlayerScreen).
        secondaryJob?.cancel()
        episodeHandoffPreparing = true
        // Viewer-facing SxEy (never meta absolute, which can be "S2E21" when raw episode=21).
        val playEpisode = selectedEpisode.playbackEpisodeNumber(selectedSeason)
        episodeHandoffTitle = "S${selectedSeason}E$playEpisode · ${selectedEpisode.title}"
        episodeHandoffArtUrl = playPreparingArtUrl(
            selectedEpisode.thumbnailUrl,
            activeContext.posterUrl ?: latestPosterUrl.ifBlank { null },
        )
        secondaryState = secondaryState.copy(
            panel = PlayerSecondaryPanel.HIDDEN,
            sourceGroups = emptyList(),
            sourceLoading = true,
            sourceError = null,
            failedSourceIds = emptySet(),
            episodeSourceId = selectedEpisode.id,
            episodeSourceTitle = episodeHandoffTitle,
            episodeSourceSeason = selectedSeason,
            episodeSourceEpisode = playEpisode,
            episodeSourceEpisodeTitle = selectedEpisode.title,
        )
        secondaryJob = scope.launch {
            try {
                var groups = emptyList<StreamGroup>()
                val settled = withTimeoutOrNull(NEXT_EPISODE_SEARCH_HARD_CAP_MS) {
                    streamsDataSource.streamGroups(
                        type = "series",
                        id = selectedEpisode.id,
                        configuredDebrid = configuredDebrid(),
                    ).collect { groups = it }
                }
                if (settled == null) {
                    episodeHandoffPreparing = false
                    secondaryState = secondaryState.copy(
                        panel = PlayerSecondaryPanel.EPISODES,
                        sourceLoading = false,
                        sourceError = "Episode sources took too long to respond. Try again.",
                    )
                    return@launch
                }
                val candidate = selectAutoPlayCandidate(
                    groups = groups,
                    context = com.sluggyard.tv.ui.app.streams.StreamScoringEngine.Context(
                        title = activeContext.title,
                        contentType = "series",
                        genres = viewModel.contentGenres()
                            ?.split(',', '|', '/')
                            ?.map { it.trim() }
                            ?.filter { it.isNotEmpty() }
                            .orEmpty(),
                        language = viewModel.contentLanguage(),
                        preferredSubtitleLanguage = playerState.subtitleStyle.preferredLanguage,
                        preferredAudioLayout = playerState.preferredAudioLayout,
                    ).let { digitalReleaseLookup?.describe(it, selectedEpisode.id, selectedSeason, playEpisode) ?: it },
                    // Full collect finished above — probes settled; allow debrid download fallback.
                    allowUncachedFallback = true,
                    linkFilters = latestLinkFilters,
                )
                if (candidate == null) {
                    episodeHandoffPreparing = false
                    secondaryState = secondaryState.copy(
                        panel = PlayerSecondaryPanel.EPISODES,
                        sourceLoading = false,
                        sourceError = "No playable source was found for this episode.",
                    )
                    return@launch
                }
                selectSource(candidate, true)
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                episodeHandoffPreparing = false
                throw cancelled
            } catch (failure: Exception) {
                episodeHandoffPreparing = false
                secondaryState = secondaryState.copy(
                    panel = PlayerSecondaryPanel.EPISODES,
                    sourceLoading = false,
                    sourceError = failure.message ?: "Episode playback could not start",
                )
            }
        }
    }

    selectSource = { candidate, forceDebridForTorrent ->
        // Cancel only prior resolve work — secondaryJob owns episode/source loads that call us.
        sourceResolveJob?.cancel()
        secondaryState = secondaryState.copy(
            sourceLoading = true,
            resolvingSource = true,
            sourceError = null,
        )
        sourceResolveJob = scope.launch {
            try {
                android.util.Log.i(
                    "SlugYardManualResolve",
                    "player prepare id=${candidate.id} forceDebrid=$forceDebridForTorrent " +
                        "cache=${candidate.cacheState} src=${candidate.sourceLabel}",
                )
                val result = withTimeoutOrNull(45_000L) {
                    manualResolution.prepare(
                        candidate.toManualSelection(
                            season = secondaryState.episodeSourceSeason ?: season,
                            episode = secondaryState.episodeSourceEpisode ?: episode,
                            // Manual Sources always force debrid for torrents so proxy URLs cannot
                            // short-circuit prepare without actually resolving.
                            forceDebridForTorrent = forceDebridForTorrent || !candidate.infoHash.isNullOrBlank(),
                        ),
                        configuredDebrid(),
                    )
                }
                if (result == null) {
                    episodeHandoffPreparing = false
                    secondaryState = secondaryState.copy(
                        sourceLoading = false,
                        resolvingSource = false,
                        sourceError = "Source resolve timed out. Choose another source.",
                        failedSourceIds = secondaryState.failedSourceIds + candidate.id,
                    )
                    return@launch
                }
                when (result) {
                    is ManualResolutionResult.Ready -> {
                        val switchingEpisode = secondaryState.episodeSourceId != null
                        val handoff = PlaybackHandoff(
                            source = result.source,
                            contentId = secondaryState.episodeSourceId ?: contentId,
                            contentType = if (switchingEpisode) "series" else contentType,
                            title = title,
                            season = secondaryState.episodeSourceSeason ?: season,
                            episode = secondaryState.episodeSourceEpisode ?: episode,
                            episodeTitle = secondaryState.episodeSourceEpisodeTitle ?: activeContext.episodeTitle,
                            addonId = addonId,
                            parentId = parentId,
                            parentType = parentType,
                            resumePositionMs = if (switchingEpisode) 0L else latestTimeline.currentPosition,
                        )
                        playingSource = handoff.source
                        activeContext = activeContext.copy(
                            contentId = handoff.contentId,
                            contentType = handoff.contentType,
                            season = handoff.season,
                            episode = handoff.episode,
                            episodeTitle = handoff.episodeTitle,
                        )
                        // Reset the checkpoint throttle baseline so the new source can save
                        // checkpoints from its own start position. Without this, a same-episode
                        // source switch inherits the old source's lastSavedPositionMs, and the
                        // distance-gate blocks all checkpoint writes for the new source until
                        // the user scrubs past the old baseline.
                        lastSavedPositionMs = 0L
                        // Fire handoff first so PlayerSystemOverlay can show Building player
                        // on the same art. Clearing preparing before that flashed the old
                        // Lottie/black loading gap between Finding stream and Building player.
                        viewModel.onEvent(PlayerEvent.OnPlaybackSourceSelected(handoff))
                        secondaryState = secondaryState.copy(
                            panel = PlayerSecondaryPanel.HIDDEN,
                            sourceLoading = false,
                            resolvingSource = false,
                            sourceError = null,
                        )
                    }
                    is ManualResolutionResult.Unavailable -> {
                        val restoreEpisodes = episodeHandoffPreparing
                        episodeHandoffPreparing = false
                        secondaryState = secondaryState.copy(
                            panel = if (restoreEpisodes) PlayerSecondaryPanel.EPISODES else secondaryState.panel,
                            sourceLoading = false,
                            resolvingSource = false,
                            sourceError = result.message,
                            failedSourceIds = secondaryState.failedSourceIds + candidate.id,
                        )
                    }
                    is ManualResolutionResult.Failed -> {
                        val restoreEpisodes = episodeHandoffPreparing
                        episodeHandoffPreparing = false
                        secondaryState = secondaryState.copy(
                            panel = if (restoreEpisodes) PlayerSecondaryPanel.EPISODES else secondaryState.panel,
                            sourceLoading = false,
                            resolvingSource = false,
                            sourceError = result.message,
                            failedSourceIds = secondaryState.failedSourceIds + candidate.id,
                        )
                    }
                }
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                episodeHandoffPreparing = false
                secondaryState = secondaryState.copy(
                    sourceLoading = false,
                    resolvingSource = false,
                    sourceError = failure.message ?: "Source could not be resolved",
                    failedSourceIds = secondaryState.failedSourceIds + candidate.id,
                )
            } finally {
                if (sourceResolveJob === coroutineContext[Job]) {
                    sourceResolveJob = null
                }
            }
        }
    }

    fun playNextEpisode(): Boolean {
        val next = playerState.nextEpisode ?: return false
        if (episodeHandoffPreparing) return true
        // Keep preparing chrome up while we search — previously we only dismissed the
        // Up-next card, so Play next looked dead and left a blank gap until handoff.
        episodeHandoffPreparing = true
        episodeHandoffTitle = "S${next.season}E${next.episode} · ${next.title}"
        episodeHandoffArtUrl = playPreparingArtUrl(
            next.thumbnail,
            activeContext.posterUrl ?: latestPosterUrl.ifBlank { null },
        )
        viewModel.onEvent(PlayerEvent.OnDismissNextEpisodeCard)
        scope.launch {
            try {
                var groups = emptyList<StreamGroup>()
                val settled = withTimeoutOrNull(NEXT_EPISODE_SEARCH_HARD_CAP_MS) {
                    streamsDataSource.streamGroups(
                        type = "series",
                        id = next.videoId,
                        configuredDebrid = configuredDebrid(),
                    ).collect { groups = it }
                }
                if (settled == null) {
                    episodeHandoffPreparing = false
                    openSources()
                    return@launch
                }
                // One dead source must not end the binge: fall through to the next best.
                val rejectedIds = mutableSetOf<String>()
                fun nextCandidate() = selectAutoPlayCandidate(
                    groups = groups,
                    excludedCandidateIds = rejectedIds,
                    context = com.sluggyard.tv.ui.app.streams.StreamScoringEngine.Context(
                        title = activeContext.title,
                        contentType = "series",
                        genres = viewModel.contentGenres()
                            ?.split(',')
                            ?.map { it.trim() }
                            ?.filter { it.isNotEmpty() }
                            .orEmpty(),
                        language = viewModel.contentLanguage(),
                        preferredSubtitleLanguage = playerState.subtitleStyle.preferredLanguage,
                        preferredAudioLayout = playerState.preferredAudioLayout,
                    ).let { digitalReleaseLookup?.describe(it, next.videoId, next.season, next.episode) ?: it },
                    allowUncachedFallback = true,
                    linkFilters = latestLinkFilters,
                )
                var result: ManualResolutionResult? = null
                while (result !is ManualResolutionResult.Ready &&
                    rejectedIds.size < MAX_NEXT_EPISODE_SOURCE_ATTEMPTS
                ) {
                    val candidate = withContext(Dispatchers.Default) { nextCandidate() } ?: break
                    rejectedIds += candidate.id
                    result = try {
                        manualResolution.prepare(
                            candidate.toManualSelection(
                                season = next.season,
                                episode = next.episode,
                                forceDebridForTorrent = !candidate.infoHash.isNullOrBlank(),
                            ),
                            configuredDebrid(),
                        )
                    } catch (cancelled: kotlinx.coroutines.CancellationException) {
                        throw cancelled
                    } catch (failure: Exception) {
                        android.util.Log.w("SlugYardAutoPick", "next episode source failed id=${candidate.id}", failure)
                        null
                    }
                }
                when (val settledResult = result) {
                    is ManualResolutionResult.Ready -> {
                        val handoff = PlaybackHandoff(
                            source = settledResult.source,
                            contentId = next.videoId,
                            contentType = "series",
                            title = activeContext.title,
                            season = next.season,
                            episode = next.episode,
                            episodeTitle = next.title,
                            addonId = addonId,
                            parentId = parentId,
                            parentType = parentType,
                        )
                        playingSource = settledResult.source
                        activeContext = activeContext.copy(
                            contentId = next.videoId,
                            season = next.season,
                            episode = next.episode,
                            episodeTitle = next.title,
                        )
                        // Keep preparing until the player loading overlay owns the frame.
                        viewModel.onEvent(PlayerEvent.OnPlaybackSourceSelected(handoff))
                    }
                    is ManualResolutionResult.Unavailable,
                    is ManualResolutionResult.Failed,
                    null,
                    -> {
                        episodeHandoffPreparing = false
                        openSources()
                    }
                }
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                episodeHandoffPreparing = false
                throw cancelled
            } catch (_: Exception) {
                episodeHandoffPreparing = false
                openSources()
            }
        }
        return true
    }

    androidx.compose.runtime.SideEffect { viewModel.setNextEpisodeHandler(::playNextEpisode) }
    DisposableEffect(viewModel) { onDispose { viewModel.setNextEpisodeHandler(null) } }

    // A source that dies (at start or halfway) is replaced by the next best one at the same spot.
    // The player has already used up its own retries by the time it reports an error.
    var recoveringSource by remember { mutableStateOf(false) }
    val deadSourceKeys = remember(contentId, season, episode) { mutableSetOf<String>() }
    LaunchedEffect(playerState.error) {
        if (playerState.error == null || recoveringSource) return@LaunchedEffect
        if (contentId.isBlank() || contentId.startsWith("torbox-cloud")) return@LaunchedEffect
        if (deadSourceKeys.size >= MAX_SOURCE_RECOVERIES) return@LaunchedEffect
        deadSourceKeys += playingSource.infoHash?.lowercase() ?: playingSource.url
        recoveringSource = true
        val resumeAt = maxOf(latestTimeline.currentPosition, lastSavedPositionMs, 0L)
        try {
            var groups = emptyList<StreamGroup>()
            withTimeoutOrNull(SOURCE_RECOVERY_SEARCH_MS) {
                streamsDataSource.streamGroups(
                    type = contentType,
                    id = contentId,
                    configuredDebrid = configuredDebrid(),
                ).collect { groups = it }
            }
            val rejectedIds = groups
                .flatMap { (it.state as? com.sluggyard.tv.ui.app.streams.StreamGroupState.Content)?.streams.orEmpty() }
                .filter { (it.infoHash?.lowercase() ?: it.directUrl) in deadSourceKeys }
                .mapTo(mutableSetOf()) { it.id }
            repeat(MAX_NEXT_EPISODE_SOURCE_ATTEMPTS) {
                val candidate = withContext(Dispatchers.Default) {
                    selectAutoPlayCandidate(
                        groups = groups,
                        excludedCandidateIds = rejectedIds,
                        context = com.sluggyard.tv.ui.app.streams.StreamScoringEngine.Context(
                            title = activeContext.title,
                            contentType = contentType,
                            genres = viewModel.contentGenres()
                                ?.split(',')
                                ?.map { it.trim() }
                                ?.filter { it.isNotEmpty() }
                                .orEmpty(),
                            language = viewModel.contentLanguage(),
                            preferredSubtitleLanguage = playerState.subtitleStyle.preferredLanguage,
                            preferredAudioLayout = playerState.preferredAudioLayout,
                        ).let { digitalReleaseLookup?.describe(it, contentId, season, episode) ?: it },
                        linkFilters = latestLinkFilters,
                    )
                } ?: return@LaunchedEffect
                rejectedIds += candidate.id
                val ready = try {
                    manualResolution.prepare(
                        candidate.toManualSelection(
                            season = season,
                            episode = episode,
                            forceDebridForTorrent = !candidate.infoHash.isNullOrBlank(),
                        ),
                        configuredDebrid(),
                    ) as? ManualResolutionResult.Ready
                } catch (cancelled: kotlinx.coroutines.CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    null
                } ?: return@repeat
                android.util.Log.i("SlugYardAutoPick", "recovered from dead source with id=${candidate.id} at=$resumeAt")
                playingSource = ready.source
                lastSavedPositionMs = 0L
                viewModel.onEvent(
                    PlayerEvent.OnPlaybackSourceSelected(
                        PlaybackHandoff(
                            source = ready.source,
                            contentId = contentId,
                            contentType = contentType,
                            title = title,
                            season = season,
                            episode = episode,
                            episodeTitle = activeContext.episodeTitle,
                            addonId = addonId,
                            parentId = parentId,
                            parentType = parentType,
                            resumePositionMs = resumeAt,
                        ),
                    ),
                )
                return@LaunchedEffect
            }
        } finally {
            recoveringSource = false
        }
    }

    LaunchedEffect(contentId, contentType, season, episode) {
        while (true) {
            kotlinx.coroutines.delay(CHECKPOINT_POLL_INTERVAL_MS)
            val snapshot = latestTimeline
            if (
                contentId.isNotBlank() &&
                snapshot.duration > 0 &&
                snapshot.currentPosition > 0 &&
                snapshot.currentPosition - lastSavedPositionMs >= CHECKPOINT_DISTANCE_MS
            ) {
                progressRepository.save(
                    PlaybackCheckpoint(
                        contentId = contentId,
                        contentType = contentType,
                        title = latestContext.title.ifBlank { latestTitle.ifBlank { "Untitled" } },
                        posterUrl = latestContext.posterUrl ?: latestPosterUrl.ifBlank { null },
                        addonId = latestContext.addonId,
                        parentId = latestContext.parentId,
                        parentType = latestContext.parentType,
                        positionMs = snapshot.currentPosition,
                        durationMs = snapshot.duration,
                        updatedAtEpochMs = System.currentTimeMillis(),
                        season = latestContext.season,
                        episode = latestContext.episode,
                        contentGenres = viewModel.contentGenres(),
                        contentLanguage = viewModel.contentLanguage(),
                    ),
                )
                lastSavedPositionMs = snapshot.currentPosition
            }
        }
    }

    DisposableEffect(contentId, contentType, season, episode) {
        val contextAtEffectStart = activeContext
        onDispose {
            if (checkpointSavedOnExit) return@onDispose
            val finalTimeline = latestTimeline
            if (contentId.isNotBlank() && finalTimeline.duration > 0) {
                // NonCancellable as the launch context (not a withContext inside the block)
                // detaches this coroutine from rememberCoroutineScope()'s own Job, which is
                // being cancelled as part of this same composition teardown -- without this,
                // the final checkpoint write on back-press/nav-away races its own scope's
                // cancellation and can be silently dropped.
                scope.launch(kotlinx.coroutines.NonCancellable) {
                    // Never remove on dispose when position is 0 — that races teardown/timeline
                    // reset and drops Continue Watching right after Back. Only persist forward.
                    if (finalTimeline.currentPosition > 0L) {
                        progressRepository.save(
                            PlaybackCheckpoint(
                                contentId = contextAtEffectStart.contentId,
                                contentType = contextAtEffectStart.contentType,
                                title = contextAtEffectStart.title.ifBlank { latestTitle.ifBlank { "Untitled" } },
                                posterUrl = contextAtEffectStart.posterUrl ?: latestPosterUrl.ifBlank { null },
                                addonId = contextAtEffectStart.addonId,
                                parentId = contextAtEffectStart.parentId,
                                parentType = contextAtEffectStart.parentType,
                                positionMs = finalTimeline.currentPosition,
                                durationMs = finalTimeline.duration,
                                updatedAtEpochMs = System.currentTimeMillis(),
                                season = contextAtEffectStart.season,
                                episode = contextAtEffectStart.episode,
                                contentGenres = viewModel.contentGenres(),
                                contentLanguage = viewModel.contentLanguage(),
                            ),
                        )
                    }
                }
            }
        }
    }

    // A sheet hands the cursor back to its button; a menu opened afresh starts on Play.
    val lastMenuAction = remember { mutableStateOf(PlayAction) }
    val menuFocus = remember { androidx.compose.ui.focus.FocusRequester() }
    val skipFocus = remember { androidx.compose.ui.focus.FocusRequester() }
    LaunchedEffect(playerState.showControls) {
        if (!playerState.showControls) lastMenuAction.value = PlayAction
    }

    Box(modifier = Modifier.fillMaxSize()) {
    PlayerScreen(
        viewModel = viewModel,
        onBackPress = { _, _, _, _, _ -> onBack() },
        onPlaybackErrorBack = onBack,
        onNextEpisode = ::playNextEpisode,
        onBeforeExit = { snapshot ->
            val exitDurationMs = if (snapshot.duration > 0L) snapshot.duration else latestTimeline.duration
            if (snapshot.currentPosition > 0L && exitDurationMs > 0L) {
                checkpointSavedOnExit = true
                val contextAtExit = activeContext
                scope.launch(kotlinx.coroutines.NonCancellable) {
                    progressRepository.save(
                        PlaybackCheckpoint(
                            contentId = contextAtExit.contentId,
                            contentType = contextAtExit.contentType,
                            title = contextAtExit.title.ifBlank { "Untitled" },
                            posterUrl = contextAtExit.posterUrl,
                            addonId = contextAtExit.addonId,
                            parentId = contextAtExit.parentId,
                            parentType = contextAtExit.parentType,
                            positionMs = snapshot.currentPosition,
                            durationMs = exitDurationMs,
                            updatedAtEpochMs = System.currentTimeMillis(),
                            season = contextAtExit.season,
                            episode = contextAtExit.episode,
                            contentGenres = viewModel.contentGenres(),
                            contentLanguage = viewModel.contentLanguage(),
                        ),
                    )
                }
            }
        },
        legacyChromeEnabled = false,
        onOpenSourcesPanel = ::openSources,
        onOpenEpisodesPanel = ::openEpisodes,
        externalSecondaryOpen = { secondaryState.panel != PlayerSecondaryPanel.HIDDEN },
        onDismissExternalSecondary = {
            secondaryJob?.cancel()
            sourceResolveJob?.cancel()
            sourceResolveJob = null
            secondaryState = secondaryState.copy(
                panel = PlayerSecondaryPanel.HIDDEN,
                sourceLoading = false,
                resolvingSource = false,
            )
        },
        controlsOverlay = { state, actions, playPauseFocusRequester, controlsTimeline ->
            PlayerControls(
                state = state,
                actions = actions,
                playPauseFocusRequester = playPauseFocusRequester,
                currentPositionMs = controlsTimeline.currentPosition,
                durationMs = controlsTimeline.duration,
                bufferedPositionMs = controlsTimeline.bufferedPosition,
                lastAction = lastMenuAction,
                menuFocusRequester = menuFocus,
                skipFocusRequester = skipFocus.takeIf { state.activeSkipInterval != null && !state.skipIntervalDismissed },
            )
        },
        secondaryOverlay = { _, _ ->
            PlayerSecondaryOverlayV2(
                state = secondaryState,
                actions = PlayerSecondaryActionsV2(
                    onDismiss = {
                        secondaryJob?.cancel()
                        sourceResolveJob?.cancel()
                        sourceResolveJob = null
                        secondaryState = secondaryState.copy(
                            panel = PlayerSecondaryPanel.HIDDEN,
                            sourceLoading = false,
                            resolvingSource = false,
                        )
                    },
                    onAudioLayoutChange = { layout ->
                        secondaryState = secondaryState.copy(preferredAudioLayout = layout)
                        viewModel.onEvent(PlayerEvent.OnPreferredAudioLayoutChanged(layout))
                    },
                    onReloadSources = {
                        val episodePanel = secondaryState.panel == PlayerSecondaryPanel.EPISODE_SOURCES
                        val requestId = if (episodePanel) secondaryState.episodeSourceId ?: contentId else contentId
                        loadPlayerSources(
                            requestType = if (episodePanel) "series" else contentType,
                            requestId = requestId,
                            panel = secondaryState.panel,
                            forceRefresh = true,
                        )
                    },
                    onSelectSourceAddon = { addon -> secondaryState = secondaryState.copy(selectedSourceAddon = addon) },
                    onSelectSource = { candidate ->
                        selectSource(candidate, !candidate.infoHash.isNullOrBlank())
                    },
                    onBackToEpisodes = {
                        secondaryJob?.cancel()
                        openEpisodes()
                    },
                    onReloadEpisodes = ::openEpisodes,
                    onSelectSeason = ::selectEpisodeSeason,
                    onSelectEpisode = ::selectEpisode,
                ),
            )
        },
        trackOverlay = { state, actions ->
            PlayerTrackOverlay(state = state, actions = actions)
        },
        skipOverlay = { state, actions, focusRequester ->
            PlayerSkipOverlay(
                state = state,
                actions = actions,
                focusRequester = focusRequester,
                menu = menuFocus,
                fromMenu = skipFocus,
            )
        },
        postPlayOverlay = { state, actions ->
            PlayerPostPlayOverlay(state = state, actions = actions)
        },
        diagnosticsOverlay = { state, actions ->
            PlayerDiagnosticsOverlay(state = state, actions = actions)
        },
        subtitleTimingOverlay = { state, _, actions ->
            val positionMs = if (state.showSubtitleTimingDialog) {
                viewModel.playbackTimeline.collectAsState().value.currentPosition
            } else {
                0L
            }
            PlayerSubtitleTimingOverlay(
                state = state,
                currentPositionMs = positionMs,
                actions = actions,
            )
        },
        systemOverlay = { state, actions ->
            PlayerSystemOverlay(state = state, actions = actions)
        },
    )
        if (recoveringSource) {
            BackHandler(onBack = onBack)
            PlayPreparingSurface(
                artUrl = playPreparingArtUrl(playerState.backdrop, activeContext.posterUrl),
                contentId = contentId,
                title = activeContext.title.ifBlank { title },
                statusMessage = "That source stopped. Switching to the next best one.",
            )
        }
        if (episodeHandoffPreparing) {
            BackHandler {
                secondaryJob?.cancel()
                episodeHandoffPreparing = false
                openEpisodes()
            }
            val backFocus = remember { FocusRequester() }
            LaunchedEffect(Unit) {
                runCatching { backFocus.requestFocus() }
            }
            PlayPreparingSurface(
                artUrl = episodeHandoffArtUrl,
                contentId = secondaryState.episodeSourceId ?: contentId,
                title = episodeHandoffTitle.ifBlank { title },
                statusMessage = "Finding the best version",
                showChooser = false,
                onChooseSource = {},
                onBack = {
                    secondaryJob?.cancel()
                    episodeHandoffPreparing = false
                    openEpisodes()
                },
                backFocusRequester = backFocus,
                modifier = Modifier
                    .fillMaxSize()
                    .zIndex(20f),
            )
        }
    }
}
