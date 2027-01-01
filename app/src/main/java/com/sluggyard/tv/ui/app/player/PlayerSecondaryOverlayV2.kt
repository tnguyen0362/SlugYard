package com.sluggyard.tv.ui.app.player

import com.sluggyard.tv.ui.design.glassPanel
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import com.sluggyard.tv.core.streamresolution.StreamCacheState
import com.sluggyard.tv.data.local.PreferredAudioLayout
import com.sluggyard.tv.ui.components.StreamBadgeChips
import com.sluggyard.tv.ui.design.SlugYardPalette
import com.sluggyard.tv.ui.design.SlugYardTvMetrics
import com.sluggyard.tv.ui.app.details.DetailsEpisode
import com.sluggyard.tv.ui.app.details.NetflixEpisodeRow
import com.sluggyard.tv.ui.app.ButtonStyle
import com.sluggyard.tv.ui.app.TvButton
import com.sluggyard.tv.ui.app.seasonDisplayLabel
import com.sluggyard.tv.ui.app.streams.VersionItem
import com.sluggyard.tv.ui.app.streams.DigitalReleasePolicy
import com.sluggyard.tv.ui.app.streams.StreamCandidate
import com.sluggyard.tv.ui.app.streams.StreamGroup
import com.sluggyard.tv.ui.app.streams.StreamGroupState
import com.sluggyard.tv.ui.app.streams.StreamPresentation

/** Hard cap before regex-heavy Sources ranking — unlimited dumps ANR'd the Onn. */
private const val MaxPlayerSourcesRanked = 60

enum class PlayerSecondaryPanel {
    HIDDEN,
    SOURCES,
    EPISODES,
    EPISODE_SOURCES,
}

data class PlayerSecondaryState(
    val title: String,
    val contentType: String = "movie",
    val panel: PlayerSecondaryPanel = PlayerSecondaryPanel.HIDDEN,
    val sourceGroups: List<StreamGroup> = emptyList(),
    val sourceLoading: Boolean = false,
    /** True only while a tapped stream is being prepared for playback. */
    val resolvingSource: Boolean = false,
    val sourceError: String? = null,
    val selectedSourceAddon: String? = null,
    val failedSourceIds: Set<String> = emptySet(),
    val digitalReleaseStatus: DigitalReleasePolicy.Status? = null,
    val preferredSubtitleLanguage: String? = null,
    /** Preferred audio layout for ranking the Sources list (Stereo / 5.1 / 7.1+). */
    val preferredAudioLayout: PreferredAudioLayout = PreferredAudioLayout.NONE,
    val episodeLoading: Boolean = false,
    val episodeError: String? = null,
    val seasons: List<Int> = emptyList(),
    val selectedSeason: Int? = null,
    val episodes: List<DetailsEpisode> = emptyList(),
    val episodeSourceId: String? = null,
    val episodeSourceTitle: String? = null,
    val episodeSourceSeason: Int? = null,
    val episodeSourceEpisode: Int? = null,
    val episodeSourceEpisodeTitle: String? = null,
)

data class PlayerSecondaryActionsV2(
    val onDismiss: () -> Unit,
    val onReloadSources: () -> Unit,
    val onSelectSourceAddon: (String?) -> Unit,
    val onSelectSource: (StreamCandidate) -> Unit,
    val onAudioLayoutChange: (PreferredAudioLayout) -> Unit = {},
    val onBackToEpisodes: () -> Unit,
    val onReloadEpisodes: () -> Unit,
    val onSelectSeason: (Int) -> Unit,
    val onSelectEpisode: (Int, DetailsEpisode) -> Unit,
)

@Composable
fun PlayerSecondaryOverlayV2(
    state: PlayerSecondaryState,
    actions: PlayerSecondaryActionsV2,
    modifier: Modifier = Modifier,
) {
    if (state.panel == PlayerSecondaryPanel.HIDDEN) return

    BackHandler { actions.onDismiss() }

    val firstFocusRequester = remember(state.panel) { FocusRequester() }
    val refreshFocusRequester = remember(state.panel) { FocusRequester() }
    val closeFocusRequester = remember(state.panel) { FocusRequester() }
    val hasFirstContent = when (state.panel) {
        PlayerSecondaryPanel.SOURCES,
        PlayerSecondaryPanel.EPISODE_SOURCES -> state.sourceGroups.any {
            (it.state as? StreamGroupState.Content)?.streams?.any { stream ->
                stream.id !in state.failedSourceIds
            } == true
        }
        PlayerSecondaryPanel.EPISODES -> state.episodes.isNotEmpty()
        PlayerSecondaryPanel.HIDDEN -> false
    }
    // Only seed focus when the panel / first content appears — not on every
    // sourceLoading flip or ranked-list refresh (that stole D-pad scroll).
    // Only once per panel: changing season reloads the list, and the cursor belongs on the season.
    var panelFocused by remember(state.panel) { mutableStateOf(false) }
    var contentSeeded by remember(state.panel) { mutableStateOf(false) }
    LaunchedEffect(state.panel, hasFirstContent) {
        if (contentSeeded) return@LaunchedEffect
        if (hasFirstContent) {
            contentSeeded = true
            firstFocusRequester.requestPlayerFocus()
        } else {
            refreshFocusRequester.requestPlayerFocus()
        }
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(SlugYardPalette.Canvas.copy(alpha = .35f)),
    ) {
        val isEpisodes = state.panel == PlayerSecondaryPanel.EPISODES
        Column(
            modifier = Modifier
                .align(Alignment.CenterEnd)
                .padding(SlugYardTvMetrics.PanelInset)
                .fillMaxHeight()
                .width(620.dp)
                .onFocusChanged { panelFocused = it.hasFocus }
                .glassPanel(RoundedCornerShape(SlugYardTvMetrics.SheetCornerRadius))
                .padding(start = 24.dp, end = 24.dp, top = 28.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = when (state.panel) {
                            PlayerSecondaryPanel.SOURCES -> "Versions"
                            PlayerSecondaryPanel.EPISODES -> seasonDisplayLabel(state.selectedSeason ?: state.seasons.firstOrNull() ?: 1)
                            PlayerSecondaryPanel.EPISODE_SOURCES -> "Versions of this episode"
                            PlayerSecondaryPanel.HIDDEN -> ""
                        },
                        style = MaterialTheme.typography.headlineMedium,
                        fontWeight = FontWeight.Bold,
                        color = SlugYardPalette.OnCanvas,
                    )
                    Text(
                        text = state.episodeSourceTitle ?: state.title,
                        style = MaterialTheme.typography.bodyMedium,
                        color = SlugYardPalette.OnCanvasMuted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                TvButton(
                    "Refresh",
                    if (isEpisodes) actions.onReloadEpisodes else actions.onReloadSources,
                    style = ButtonStyle.Ghost,
                    focusRequester = refreshFocusRequester,
                )
                TvButton("Close", actions.onDismiss, style = ButtonStyle.Ghost, focusRequester = closeFocusRequester)
            }

            when (state.panel) {
                PlayerSecondaryPanel.SOURCES,
                PlayerSecondaryPanel.EPISODE_SOURCES,
                -> SourceContent(state, actions, firstFocusRequester, { panelFocused })

                PlayerSecondaryPanel.EPISODES -> EpisodeContent(state, actions, firstFocusRequester)
                PlayerSecondaryPanel.HIDDEN -> Unit
            }
        }
    }
}

@Composable
private fun ColumnScope.SourceContent(
    state: PlayerSecondaryState,
    actions: PlayerSecondaryActionsV2,
    firstFocusRequester: FocusRequester,
    panelHasFocus: () -> Boolean,
) {
    val addonNames = state.sourceGroups.map(StreamGroup::addonName).distinct()
    if (addonNames.size > 1) {
        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            item {
                SourceAddonChip(
                    label = "All",
                    selected = state.selectedSourceAddon == null,
                    onClick = { actions.onSelectSourceAddon(null) },
                )
            }
            items(addonNames, key = { it }) { name ->
                SourceAddonChip(
                    label = name,
                    selected = state.selectedSourceAddon == name,
                    onClick = { actions.onSelectSourceAddon(name) },
                )
            }
        }
    }

    AudioLayoutStrip(
        current = state.preferredAudioLayout,
        onSelect = actions.onAudioLayoutChange,
    )

    // Keep the last ranked list visible while re-ranking. Identity ignores cache-state churn
    // (probe spam) so we don't re-sort hundreds of rows on every TorBox tick.
    var candidates by remember(state.panel) { mutableStateOf<List<StreamCandidate>>(emptyList()) }
    // "None found" may only be said about a list that has actually been worked out.
    var ranking by remember(state.panel) { mutableStateOf(true) }
    // Drop the previous All/addon list immediately on chip change so stale rows aren't clickable.
    LaunchedEffect(state.selectedSourceAddon) {
        candidates = emptyList()
        ranking = true
    }
    val rankingIdentity = remember(
        state.sourceGroups,
        state.selectedSourceAddon,
        state.failedSourceIds,
    ) {
        state.sourceGroups.joinToString("|") { group ->
            val content = group.state as? StreamGroupState.Content
            val count = content?.streams?.size ?: -1
            val head = content?.streams?.firstOrNull()?.id.orEmpty()
            val tail = content?.streams?.lastOrNull()?.id.orEmpty()
            "${group.addonId}:${group.state::class.simpleName}:$count:$head:$tail"
        } + "#${state.selectedSourceAddon}#${state.failedSourceIds.size}"
    }
    LaunchedEffect(
        rankingIdentity,
        state.title,
        state.contentType,
        state.preferredSubtitleLanguage,
        state.preferredAudioLayout,
        state.digitalReleaseStatus,
    ) {
        ranking = true
        val next = withContext(Dispatchers.Default) {
            val values = state.sourceGroups
                .filter { state.selectedSourceAddon == null || it.addonName == state.selectedSourceAddon }
                .flatMap { group ->
                    (group.state as? StreamGroupState.Content)?.streams.orEmpty()
                }
                .filterNot { it.id in state.failedSourceIds }
            // Cap before full regex ranking — unlimited dumps froze Sources (ANR on main/Default).
            val pool = if (values.size <= MaxPlayerSourcesRanked) {
                values
            } else {
                values
                    .sortedWith(
                        compareByDescending<StreamCandidate> {
                            it.cacheState == com.sluggyard.tv.core.streamresolution.StreamCacheState.CACHED
                        }.thenByDescending { it.seeders ?: 0 },
                    )
                    .take(MaxPlayerSourcesRanked)
            }
            com.sluggyard.tv.ui.app.streams.StreamScoringEngine.rankedCandidates(
                pool,
                com.sluggyard.tv.ui.app.streams.StreamScoringEngine.Context(
                    title = state.title,
                    contentType = state.contentType,
                    preferredSubtitleLanguage = state.preferredSubtitleLanguage,
                    preferredAudioLayout = state.preferredAudioLayout,
                    digitalReleaseStatus = state.digitalReleaseStatus,
                ),
            )
        }
        candidates = next
        ranking = false
    }
    // Different sources can reuse an id, and a repeated key crashes the list.
    val keyedCandidates = remember(candidates) {
        val seen = mutableMapOf<String, Int>()
        candidates.map { candidate ->
            val repeat = seen.merge(candidate.id, 1, Int::plus)!! - 1
            (if (repeat == 0) candidate.id else "${candidate.id}~$repeat") to candidate
        }
    }
    val listState = rememberLazyListState()
    // The list re-sorts while sources are still answering. The cursor stays on the version the
    // viewer picked out, or on the best one if they have not moved yet.
    var cursorKey by remember(state.panel) { mutableStateOf<String?>(null) }
    var listHasFocus by remember(state.panel) { mutableStateOf(false) }
    var movedByViewer by remember(state.panel) { mutableStateOf(false) }
    val targetIndex = keyedCandidates.indexOfFirst { it.first == cursorKey }
        .takeIf { movedByViewer && it >= 0 } ?: 0
    LaunchedEffect(keyedCandidates) {
        if (keyedCandidates.isEmpty()) return@LaunchedEffect
        val wasInList = listHasFocus
        repeat(2) { withFrameNanos { } }
        // Leave the cursor alone when it is on a filter or a button.
        if (cursorKey != null && !wasInList && panelHasFocus()) return@LaunchedEffect
        if (listState.layoutInfo.visibleItemsInfo.none { it.index == targetIndex }) listState.scrollToItem(targetIndex)
        if (targetIndex == 0) listState.scrollToItem(0)
        firstFocusRequester.requestPlayerFocus()
    }
    // Keep feedback visible while candidates remain listed (prepare can take ~45s on TorBox).
    if (state.sourceError != null) {
        Text(state.sourceError, color = SlugYardPalette.Danger)
    } else if (state.resolvingSource) {
        Text("Starting this version", color = SlugYardPalette.OnCanvasMuted)
    }
    if (candidates.isNotEmpty()) {
        LazyColumn(
            state = listState,
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .onFocusChanged { listHasFocus = it.hasFocus }
                .onPreviewKeyEvent { event ->
                    if (event.type == KeyEventType.KeyDown) movedByViewer = true
                    false
                }
                // Keep D-pad Up/Down inside the list so focus at the bottom can walk back up.
                .focusGroup(),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            itemsIndexed(keyedCandidates, key = { _, keyed -> keyed.first }) { index, (key, candidate) ->
                VersionItem(
                    stream = candidate,
                    onClick = { actions.onSelectSource(candidate) },
                    focusRequester = firstFocusRequester.takeIf { index == targetIndex },
                    qualityWidth = 132.dp,
                    modifier = Modifier.onFocusChanged {
                        if (it.isFocused) {
                            cursorKey = key
                        }
                    },
                )
            }
        }
    } else {
        val message = when {
            ranking && state.sourceError == null ||
                state.sourceLoading ||
                state.sourceGroups.any { it.state is StreamGroupState.Loading } ->
                "Looking for versions"
            state.sourceError != null -> state.sourceError
            state.sourceGroups.any { it.state is StreamGroupState.Error } ->
                state.sourceGroups.firstNotNullOfOrNull { (it.state as? StreamGroupState.Error)?.message }
            else -> "No other version found"
        }
        Text(message ?: "No other version found", color = if (state.sourceError != null) SlugYardPalette.Danger else SlugYardPalette.OnCanvasMuted)
    }
}

@Composable
private fun EpisodeContent(
    state: PlayerSecondaryState,
    actions: PlayerSecondaryActionsV2,
    firstFocusRequester: FocusRequester,
) {
    if (state.seasons.size > 1) {
        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            items(state.seasons, key = { it }) { season ->
                TvButton(
                    seasonDisplayLabel(season),
                    { actions.onSelectSeason(season) },
                    style = ButtonStyle.Ghost,
                    selected = state.selectedSeason == season,
                )
            }
        }
    }
    if (state.episodeSourceId != null && (state.sourceLoading || state.sourceError != null)) {
        Text(
            text = when {
                state.sourceLoading -> "Finding the best version"
                else -> state.sourceError ?: "Episode playback could not start"
            },
            color = if (state.sourceError != null) SlugYardPalette.Danger else SlugYardPalette.OnCanvasMuted,
        )
    }
    if (state.episodes.isNotEmpty()) {
        LazyColumn(verticalArrangement = Arrangement.spacedBy(18.dp)) {
            itemsIndexed(state.episodes, key = { index, episode -> "$index:${episode.id}" }) { index, episode ->
                NetflixEpisodeRow(
                    episode = episode,
                    onClick = { actions.onSelectEpisode(state.selectedSeason ?: 1, episode) },
                    focusRequester = if (index == 0) firstFocusRequester else null,
                )
            }
        }
    } else {
        Text(
            text = when {
                state.episodeLoading -> "Loading episodes"
                state.episodeError != null -> state.episodeError
                else -> "No episodes available"
            },
            color = if (state.episodeError != null) SlugYardPalette.Danger else SlugYardPalette.OnCanvasMuted,
        )
    }
}

@Composable
private fun SourceAddonChip(label: String, selected: Boolean, onClick: () -> Unit) {
    TvButton(label, onClick, style = ButtonStyle.Ghost, selected = selected)
}

/**
 * In-Sources audio preference strip. Re-ranks the list live via
 * preferredAudioLayout (no refetch) and persists through the settings event.
 */
@Composable
private fun AudioLayoutStrip(
    current: PreferredAudioLayout,
    onSelect: (PreferredAudioLayout) -> Unit,
) {
    val options = listOf(
        PreferredAudioLayout.NONE to "Any",
        PreferredAudioLayout.STEREO to "Stereo",
        PreferredAudioLayout.SURROUND_5_1 to "5.1",
        PreferredAudioLayout.SURROUND_7_1 to "7.1+",
    )
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier.fillMaxWidth().padding(top = 4.dp, bottom = 8.dp),
    ) {
        Text(
            "Prefer",
            style = MaterialTheme.typography.labelLarge,
            color = SlugYardPalette.OnCanvasMuted,
        )
        options.forEach { (layout, label) ->
            SourceAddonChip(
                label = label,
                selected = current == layout,
                onClick = { onSelect(layout) },
            )
        }
    }
}
