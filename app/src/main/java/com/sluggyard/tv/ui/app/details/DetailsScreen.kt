package com.sluggyard.tv.ui.app.details

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.BringIntoViewSpec
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.VideoLibrary
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import coil3.size.Size
import com.sluggyard.tv.ui.app.ButtonStyle
import com.sluggyard.tv.ui.app.TitleLogo
import com.sluggyard.tv.ui.app.TvButton
import com.sluggyard.tv.ui.app.preferLargePosterUrl
import com.sluggyard.tv.ui.app.preferTvBackdropUrl
import com.sluggyard.tv.ui.app.requestFocusReliably
import com.sluggyard.tv.ui.app.seasonDisplayLabel
import com.sluggyard.tv.ui.app.selectOrHold
import com.sluggyard.tv.ui.app.titleLogoUrl
import com.sluggyard.tv.ui.design.SlugYardPalette
import com.sluggyard.tv.ui.design.tvLift
import com.sluggyard.tv.ui.design.SlugYardTvMetrics
import kotlinx.coroutines.launch

data class DetailsEpisode(
    val id: String,
    // Addon-reported episode field (may be season-local **or** continuous across seasons).
    // Prefer [id] / [displayNumber] for viewer-facing SxEy and debrid season-local matching.
    val number: Int,
    val title: String,
    val releaseLabel: String?,
    val thumbnailUrl: String?,
    val watched: Boolean,
    // 1-based position within this episode's season (badge, a11y "Episode N", handoff SxEy).
    // Never the series-wide absolute index when seasons are grouped.
    val displayNumber: Int = number,
    val description: String? = null,
    /** Air date as the catalog sent it; [releaseLabel] is for display only. */
    val released: String? = null,
) {
    /**
     * Episode number to use for season-scoped playback resolve (TorBox/file patterns, SxEy labels).
     * Prefer TV-facing [displayNumber]; fall back to trailing `:e` on the video id; then meta [number].
     */
    fun playbackEpisodeNumber(forSeason: Int): Int {
        val fromId = id.trim().split(':').takeIf { it.size >= 3 }?.let { parts ->
            val seasonPart = parts[parts.lastIndex - 1].toIntOrNull()
            val episodePart = parts.last().toIntOrNull()
            if (seasonPart == forSeason && episodePart != null && episodePart > 0) episodePart else null
        }
        return fromId ?: displayNumber.takeIf { it > 0 } ?: number
    }
}

data class DetailsSeason(
    val number: Int,
    val episodes: List<DetailsEpisode>,
    val fullyWatched: Boolean,
)

data class DetailsState(
    val id: String,
    val title: String,
    val backdropUrl: String?,
    val posterUrl: String?,
    val metadata: String,
    val description: String,
    val genres: List<String>,
    val cast: List<String> = emptyList(),
    val directors: List<String> = emptyList(),
    val imdbRating: String? = null,
    /** WatchHub (and similar) "where to stream" labels — informational only. */
    val availability: List<String> = emptyList(),
    val inLibrary: Boolean,
    val isSeries: Boolean,
    val seasons: List<DetailsSeason> = emptyList(),
    val selectedSeason: Int? = null,
    val contentLanguage: String? = null,
    val country: String? = null,
)

data class DetailsRelatedPoster(
    val id: String,
    val title: String,
    val imageUrl: String?,
    val contentType: String?,
    val addonId: String?,
)

/**
 * Title page. One button says exactly what it will play; a show's episodes are on the same screen
 * and open at the one the viewer is up to. Recommendations open as an overlay that Back closes.
 */
@Composable
fun DetailsScreen(
    state: DetailsState,
    /** "Resume S2 E4", "Play S1 E1", "Play". */
    playLabel: String,
    /** Episode the play button refers to; the row starts there. */
    nextEpisodeId: String?,
    onPlay: () -> Unit,
    onChooseVersion: () -> Unit,
    onLibraryChanged: (Boolean) -> Unit,
    onSeasonSelected: (Int) -> Unit,
    onMarkSeasonWatched: (Int) -> Unit,
    onEpisodeSelected: (Int, DetailsEpisode) -> Unit,
    onEpisodeWatchedChanged: (DetailsEpisode, Boolean) -> Unit,
    related: List<DetailsRelatedPoster> = emptyList(),
    relatedLoading: Boolean = false,
    onRelatedSelected: (DetailsRelatedPoster) -> Unit = {},
    contentFocusRequester: FocusRequester,
    modifier: Modifier = Modifier,
) {
    val selectedSeason = state.seasons.firstOrNull { it.number == state.selectedSeason }
        ?: state.seasons.firstOrNull()
    var showRelated by remember(state.id) { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val showEpisodes = state.isSeries && selectedSeason != null

    LaunchedEffect(state.id) { contentFocusRequester.requestFocusReliably(retries = 10) }

    Box(modifier = modifier.fillMaxSize().background(SlugYardPalette.Canvas)) {
        DetailsBackdrop(state)
        Column(modifier = Modifier.fillMaxSize()) {
            Column(
                modifier = Modifier
                    .weight(1f)
                    .padding(
                        start = SlugYardTvMetrics.ScreenHorizontalInset,
                        end = SlugYardTvMetrics.ScreenHorizontalInset,
                        top = 24.dp,
                        bottom = if (showEpisodes) 0.dp else 56.dp,
                    ),
                verticalArrangement = if (showEpisodes) Arrangement.Top else Arrangement.Bottom,
            ) {
                DetailsFacts(state, compact = showEpisodes)
                Spacer(Modifier.height(18.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    TvButton(
                        playLabel,
                        onPlay,
                        icon = Icons.Default.PlayArrow,
                        focusRequester = contentFocusRequester,
                    )
                    TvButton(
                        if (state.inLibrary) "In my list" else "My list",
                        { onLibraryChanged(!state.inLibrary) },
                        icon = if (state.inLibrary) Icons.Default.Check else Icons.Default.Add,
                        selected = state.inLibrary,
                    )
                    TvButton("Versions", onChooseVersion, icon = Icons.Default.SwapHoriz)
                    TvButton("More like this", { showRelated = true }, icon = Icons.Default.VideoLibrary)
                }
                if (state.isSeries && state.seasons.isEmpty()) {
                    Text(
                        "No episodes are listed for this show yet.",
                        modifier = Modifier.padding(top = 20.dp),
                        style = MaterialTheme.typography.bodyLarge,
                        color = SlugYardPalette.OnCanvasMuted,
                    )
                }
            }
            if (showEpisodes) {
                DetailsEpisodes(
                    state = state,
                    season = selectedSeason!!,
                    nextEpisodeId = nextEpisodeId,
                    onSeasonSelected = onSeasonSelected,
                    onMarkSeasonWatched = onMarkSeasonWatched,
                    onEpisodeSelected = onEpisodeSelected,
                    onEpisodeWatchedChanged = onEpisodeWatchedChanged,
                )
            }
        }
        if (showRelated) {
            DetailsRelatedOverlay(
                related = related,
                relatedLoading = relatedLoading,
                onDismiss = {
                    showRelated = false
                    scope.launch { contentFocusRequester.requestFocusReliably(retries = 8) }
                },
                onRelatedSelected = onRelatedSelected,
                modifier = Modifier.fillMaxSize().zIndex(6f),
            )
        }
    }
}

@Composable
private fun DetailsBackdrop(state: DetailsState) {
    val context = LocalContext.current
    AsyncImage(
        model = remember(state.id, state.backdropUrl, state.posterUrl) {
            val url = preferTvBackdropUrl(state.backdropUrl) ?: preferLargePosterUrl(state.posterUrl)
            ImageRequest.Builder(context)
                .data(url)
                .size(Size(1280, 720))
                .memoryCacheKey("details-backdrop:${state.id}:$url")
                .diskCacheKey("details-backdrop:${state.id}:$url")
                .build()
        },
        contentDescription = null,
        modifier = Modifier.fillMaxSize(),
        contentScale = ContentScale.Crop,
        alignment = Alignment.TopCenter,
        alpha = if (state.backdropUrl != null) 1f else 0.38f,
    )
    Box(Modifier.fillMaxSize().background(DetailsSideScrim).background(DetailsBottomScrim))
}

private val DetailsSideScrim = Brush.horizontalGradient(
    0f to SlugYardPalette.Canvas.copy(alpha = 0.95f),
    0.36f to SlugYardPalette.Canvas.copy(alpha = 0.72f),
    0.72f to Color.Transparent,
)
private val DetailsBottomScrim = Brush.verticalGradient(
    0.3f to Color.Transparent,
    0.64f to SlugYardPalette.Canvas.copy(alpha = 0.88f),
    0.94f to SlugYardPalette.Canvas,
)

@Composable
private fun DetailsFacts(state: DetailsState, compact: Boolean) {
    TitleLogo(
        logoUrl = titleLogoUrl(state.id),
        title = state.title,
        modifier = Modifier.width(320.dp).height(if (compact) 68.dp else 96.dp),
    )
    Spacer(Modifier.height(12.dp))
    val facts = buildList {
        state.metadata
            .replace(Regex("""★\s*[\d.]+\s*IMDb"""), "")
            .split("·")
            .map(String::trim)
            .filter(String::isNotBlank)
            .forEach(::add)
        state.genres.take(2).joinToString(", ").takeIf(String::isNotBlank)?.let(::add)
        state.imdbRating?.takeIf(String::isNotBlank)?.let { add("IMDb $it") }
    }.distinct().joinToString("   ")
    if (facts.isNotBlank()) {
        Text(
            facts,
            style = MaterialTheme.typography.titleSmall,
            color = SlugYardPalette.OnCanvas,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Spacer(Modifier.height(6.dp))
    }
    if (state.description.isNotBlank()) {
        Text(
            state.description,
            modifier = Modifier.width(470.dp),
            style = MaterialTheme.typography.bodyMedium,
            color = Color(0xFFD5D5D8),
            maxLines = if (compact) 3 else 5,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun DetailsEpisodes(
    state: DetailsState,
    season: DetailsSeason,
    nextEpisodeId: String?,
    onSeasonSelected: (Int) -> Unit,
    onMarkSeasonWatched: (Int) -> Unit,
    onEpisodeSelected: (Int, DetailsEpisode) -> Unit,
    onEpisodeWatchedChanged: (DetailsEpisode, Boolean) -> Unit,
) {
    val seasonFocusRequester = remember { FocusRequester() }
    val episodeFocusRequester = remember(season.number) { FocusRequester() }
    val entryIndex = remember(season.number, season.episodes.size, nextEpisodeId) {
        season.episodes.indexOfFirst { it.id == nextEpisodeId }.coerceAtLeast(0)
    }
    val listState = rememberLazyListState()
    LaunchedEffect(season.number, entryIndex) { listState.scrollToItem(entryIndex) }
    val inset = SlugYardTvMetrics.ScreenHorizontalInset
    val insetPx = with(LocalDensity.current) { inset.toPx() }
    val pinSpec = remember(insetPx) {
        object : BringIntoViewSpec {
            override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float) = offset - insetPx
        }
    }
    Column(modifier = Modifier.padding(top = 10.dp, bottom = 18.dp)) {
        LazyRow(
            modifier = Modifier.focusRestorer(seasonFocusRequester),
            contentPadding = PaddingValues(horizontal = inset),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            items(state.seasons, key = DetailsSeason::number) { item ->
                TvButton(
                    seasonDisplayLabel(item.number),
                    { onSeasonSelected(item.number) },
                    style = ButtonStyle.Ghost,
                    selected = item.number == season.number,
                    focusRequester = seasonFocusRequester.takeIf { item.number == season.number },
                )
            }
            item(key = "mark") {
                TvButton(
                    if (season.fullyWatched) "Season watched" else "Mark season watched",
                    { if (!season.fullyWatched) onMarkSeasonWatched(season.number) },
                    style = ButtonStyle.Ghost,
                    // Stays focusable once done; disabling it would drop the cursor.
                    selected = season.fullyWatched,
                    icon = Icons.Default.Check,
                )
            }
        }
        Spacer(Modifier.height(10.dp))
        CompositionLocalProvider(LocalBringIntoViewSpec provides pinSpec) {
            LazyRow(
                state = listState,
                modifier = Modifier.focusRestorer(episodeFocusRequester),
                contentPadding = PaddingValues(horizontal = inset),
                horizontalArrangement = Arrangement.spacedBy(SlugYardTvMetrics.RowGap),
            ) {
                itemsIndexed(season.episodes, key = { index, episode -> "$index:${episode.id}" }) { index, episode ->
                    EpisodeCard(
                        episode = episode,
                        onSelect = { onEpisodeSelected(season.number, episode) },
                        onHold = { onEpisodeWatchedChanged(episode, !episode.watched) },
                        modifier = if (index == entryIndex) {
                            Modifier.focusRequester(episodeFocusRequester)
                        } else {
                            Modifier
                        },
                    )
                }
            }
        }
        Spacer(Modifier.height(8.dp))
        Text(
            "Hold OK on an episode to mark it watched or unwatched.",
            modifier = Modifier.padding(horizontal = inset),
            style = MaterialTheme.typography.labelMedium,
            color = SlugYardPalette.OnCanvasMuted,
        )
    }
}

@Composable
private fun EpisodeCard(
    episode: DetailsEpisode,
    onSelect: () -> Unit,
    onHold: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val shape = RoundedCornerShape(SlugYardTvMetrics.CardCornerRadius)
    val title = remember(episode) { episode.resolvedDisplayTitle() }
    Column(
        modifier = modifier
            .width(204.dp)
            .selectOrHold(onSelect, onHold)
            .clickable(interactionSource = interaction, indication = null, onClick = onSelect)
            .semantics {
                contentDescription = "Episode ${episode.displayNumber}: $title. " +
                    if (episode.watched) "Watched. Hold OK to mark unwatched." else "Hold OK to mark watched."
                role = Role.Button
            },
    ) {
        Box(
            modifier = Modifier
                .size(204.dp, 115.dp)
                .tvLift(focused, shape)
                .background(SlugYardPalette.SurfaceElevated),
        ) {
            AsyncImage(
                model = episode.thumbnailUrl,
                contentDescription = null,
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Crop,
            )
            if (episode.watched) {
                Icon(
                    Icons.Default.Check,
                    contentDescription = null,
                    tint = Color.White,
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(8.dp)
                        .clip(CircleShape)
                        .background(SlugYardPalette.Canvas.copy(alpha = 0.8f))
                        .padding(4.dp)
                        .size(14.dp),
                )
            }
        }
        Spacer(Modifier.height(11.dp))
        Text(
            "${episode.displayNumber}. $title",
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.SemiBold,
            color = SlugYardPalette.OnCanvas,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Text(
            if (episode.watched) "Watched" else episode.releaseLabel.orEmpty(),
            style = MaterialTheme.typography.labelMedium,
            color = SlugYardPalette.OnCanvasMuted,
            maxLines = 1,
        )
    }
}
