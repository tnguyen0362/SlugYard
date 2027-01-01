package com.sluggyard.tv.ui.app.home

import android.app.ActivityManager
import android.content.Context
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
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
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.focusable
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.MutableState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.flow.first
import androidx.compose.runtime.key as composeKey
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import coil3.compose.AsyncImage
import coil3.imageLoader
import coil3.memory.MemoryCache
import coil3.request.ImageRequest
import coil3.size.Size
import com.sluggyard.tv.ui.design.SlugYardPalette
import com.sluggyard.tv.ui.design.TvEaseOut
import com.sluggyard.tv.ui.design.tvLift
import com.sluggyard.tv.ui.design.SlugYardTvMetrics
import com.sluggyard.tv.ui.app.preferCardBackdropUrl
import com.sluggyard.tv.ui.app.cardPosterUrl
import com.sluggyard.tv.ui.app.preferLargePosterUrl
import com.sluggyard.tv.ui.app.preferTvBackdropUrl
import com.sluggyard.tv.ui.app.requestFocusReliably
import com.sluggyard.tv.ui.app.selectOrHold
import com.sluggyard.tv.ui.app.TitleLogo
import com.sluggyard.tv.ui.app.titleBackdropUrl
import com.sluggyard.tv.ui.app.titleLogoUrl
import com.sluggyard.tv.ui.app.contentTypeLabel
import com.sluggyard.tv.ui.app.episodeLabel
import com.sluggyard.tv.ui.app.horizontalFocusBounds
import com.sluggyard.tv.ui.app.verticalFocusExits
import androidx.compose.runtime.snapshotFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import com.sluggyard.tv.ui.util.DpadVerticalNeighbors
import com.sluggyard.tv.ui.util.LocalDpadVerticalNeighbors
import com.sluggyard.tv.ui.util.dpadRepeatThrottle
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlin.math.roundToInt

data class HomePoster(
    val id: String,
    val title: String,
    val imageUrl: String?,
    val progressFraction: Float? = null,
    val addonId: String? = null,
    val contentType: String? = null,
    // Present only for Continue Watching tiles resumed from a saved episode checkpoint; carried
    // through to Streams(...) so resuming an episode doesn't lose season/episode identity.
    val season: Int? = null,
    val episode: Int? = null,
    val parentId: String? = null,
    val parentType: String? = null,
    val resumePositionMs: Long = 0L,
    /** Short synopsis shown on the focused poster — from catalog meta when available. */
    val summary: String? = null,
    /** Landscape / backdrop art when the catalog provides it (preferred for wide focus). */
    val backdropUrl: String? = null,
    val contentGenres: String? = null,
    val contentLanguage: String? = null,
    /** Numeric score for landscape focus chrome, e.g. "7.8". */
    val ratingLabel: String? = null,
    /** "IMDb" or "TMDB" when [ratingLabel] is set. */
    val ratingSource: String? = null,
    /** True for a next-up tile: play opens the next unwatched episode, not a resume. */
    val nextUp: Boolean = false,
)

data class HomeRow(
    val id: String,
    val title: String,
    val posters: List<HomePoster>,
)

data class Hero(
    val id: String,
    val title: String,
    val backdropUrl: String?,
    // Threaded through to playback (Streams -> Player -> saved checkpoint) so a hero Play tap
    // that skips Details entirely still saves Continue Watching art instead of leaving the
    // checkpoint's posterUrl permanently null. See AppShell's Streams(...) construction.
    val posterUrl: String? = null,
    val summary: String,
    val contextTag: String,
    val descriptorTag: String? = null,
    val addonId: String,
    val contentType: String,
)

data class HomeState(
    val hero: Hero? = null,
    val heroCandidates: List<Hero> = emptyList(),
    val rows: List<HomeRow> = emptyList(),
    val isLoading: Boolean = false,
    val statusMessage: String? = null,
)

/**
 * Pins the focused shelf to the top of the shelf area, title included, so the cursor row never
 * moves on screen: Up/Down changes what is in the row, not where the viewer has to look.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun rememberHomeBringIntoViewSpec(): BringIntoViewSpec {
    val titleBlockPx = with(LocalDensity.current) { HomeShelfTitleBlock.toPx() }
    return remember(titleBlockPx) {
        object : BringIntoViewSpec {
            override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float): Float =
                offset - titleBlockPx
        }
    }
}

/**
 * Netflix/TV horizontal rails: pin the focused card near the leading edge so trailing posters
 * (and their titles) stay visible. LazyList clamps at the ends of the row.
 *
 * Applied only inside [PosterRow]'s LazyRow — must not replace the vertical catalog spec.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun rememberHomeHorizontalBringIntoViewSpec(): BringIntoViewSpec {
    val density = LocalDensity.current
    val leadingInsetPx = with(density) { HomeShelfInset.toPx() }
    return remember(leadingInsetPx) {
        object : BringIntoViewSpec {
            override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float): Float {
                return homeCatalogHorizontalScrollDistance(
                    offset = offset,
                    leadingInsetPx = leadingInsetPx,
                )
            }
        }
    }
}

private val StayPut: () -> Unit = {}

private val HomeContentStart = SlugYardTvMetrics.ScreenHorizontalInset
private val HomeShelfInset = HomeContentStart

private val HomeShelfTitleHeight = 26.dp
/** Shelf title plus its gap: what sits above the cards when a shelf is pinned. */
private val HomeShelfTitleBlock = HomeShelfTitleHeight + SlugYardTvMetrics.ShelfTitleGap
private val HomeShelfTrailingGap = 24.dp

/** Wait for the cursor to rest before loading full-screen art, so a fast scroll loads none. */
/** How long the cursor must rest on a card before it opens. */
private const val HomeExpandRestMs = 90L

private const val HomeSpotlightSettleMs = 180L

/** Focused Home tiles expand to a real ~16:9 layout width (pushes neighbors — no overlap). */
private const val HomePosterLandscapeAspect = 16f / 9f
/** Neighbor portrait warm-cache window after focus settles (leading..trailing). */
private const val HomePosterPrefetchBehind = 1
private const val HomePosterPrefetchAhead = 4
/**
 * Landscape warm around focus. Keep tight: too many concurrent Metahub/TMDB decodes make
 * catalog-to-catalog hops stall the main thread on mid-range TV boxes (Onn 4K Pro).
 */
private const val HomeBackdropPrefetchBehind = 1
private const val HomeBackdropPrefetchAhead = 4
/** Popular/Featured (Metahub full-HD) get a slightly wider window, still not a decode storm. */
private const val HomeBackdropPrefetchAheadPrimary = 6
/** Visible LazyRow warm window for portraits. */
private const val HomePosterScrollWarmBehind = 1
private const val HomePosterScrollWarmAhead = 4
/** Eager portrait warm of leading cards during splash (no focus yet). */
private const val HomePosterWarmFirst = 8
private const val HomePosterPrefetchSettleMs = 48L
private const val HomePosterRetryMax = 2
private const val HomePosterRetryDelayMs = 140L

private fun isLowRamTv(context: Context): Boolean {
    val am = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
    return am?.isLowRamDevice == true
}

/** Rows whose entry cards can receive the next vertical focus move. */
internal fun homeVerticalWarmRowIndices(
    rowCount: Int,
    focusedRowIndex: Int,
    firstCatalogRowIndex: Int,
): List<Int> {
    if (rowCount <= 0) return emptyList()
    val first = firstCatalogRowIndex.coerceIn(0, rowCount - 1)
    if (focusedRowIndex !in 0 until rowCount) {
        return listOf(first, (first + 1).coerceAtMost(rowCount - 1)).distinct()
    }
    return buildList {
        add(if (focusedRowIndex == rowCount - 1) first else focusedRowIndex + 1)
        if (focusedRowIndex > 0) add(focusedRowIndex - 1)
    }.distinct()
}

/** Vertical LazyColumn shelf bring-into-view (nav clearance). */
internal fun homeCatalogVerticalScrollDistance(
    offset: Float,
    size: Float,
    containerSize: Float,
    topInsetPx: Float,
    bottomInsetPx: Float,
): Float {
    val trailingEdge = offset + size
    // Button-sized targets: never pin toward the top — Home restores the hero via scrollToItem(0).
    if (size <= 96f) {
        return when {
            trailingEdge > containerSize - bottomInsetPx ->
                trailingEdge - containerSize + bottomInsetPx
            else -> 0f
        }
    }
    return when {
        offset < topInsetPx -> offset - topInsetPx
        trailingEdge > containerSize - bottomInsetPx -> trailingEdge - containerSize + bottomInsetPx
        else -> 0f
    }
}

/** Horizontal LazyRow focus bring-into-view — leading-edge pin (not trailing / centered). */
internal fun homeCatalogHorizontalScrollDistance(
    offset: Float,
    leadingInsetPx: Float,
): Float = offset - leadingInsetPx

internal fun heroDownCatalogRowIndex(rowIds: List<String>): Int {
    val continueWatching = rowIds.indexOf("continue_watching")
    if (continueWatching >= 0) return continueWatching
    return rowIds.indexOfFirst { it != "continue_watching" }.let { if (it < 0) 0 else it }
}

/** What the title area above the shelves needs beyond the catalog row itself. */
data class HomeSpotlight(
    val logoUrl: String? = null,
    val backdropUrl: String? = null,
    val summary: String? = null,
    /** Year, length and genres, already formatted. */
    val metadata: String? = null,
)

/** Where the viewer was, owned by the caller so it survives opening a title and coming back. */
class HomeFocusMemory {
    var rowId: String? = null
    val posterIndexByRow = mutableMapOf<String, Int>()
    /** Until the first key press, focus follows the top row as rows arrive out of order. */
    var userMoved = false
}

/**
 * Home, Movies and Shows.
 *
 * The highlighted poster drives the whole screen: its artwork fills the background and its logo,
 * facts and synopsis sit above the shelves. There is no separate hero to scroll past, so the
 * first press of OK after launch resumes whatever is in Continue watching.
 *
 * Data ownership and network fetching live outside this composable, so a row can appear, update
 * or fail without resetting focus or rebuilding unrelated shelves.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun HomeScreen(
    state: HomeState,
    onPosterSelected: (HomePoster) -> Unit,
    onRetry: () -> Unit,
    loadSpotlight: suspend (HomePoster) -> HomeSpotlight?,
    modifier: Modifier = Modifier,
    onContinueWatchingSelected: ((HomePoster) -> Unit)? = null,
    onContinueWatchingLongPress: ((HomePoster) -> Unit)? = null,
    /** The side menu hands focus back through this; it returns to the last highlighted poster. */
    contentFocusRequester: FocusRequester,
    /** Up from the first row. */
    onExitUp: () -> Unit,
    /** Full-screen picture now showing, for surfaces that float over it. */
    onArtworkChanged: (String?) -> Unit = {},
    /** False while something else (splash, side menu) owns focus. */
    requestInitialFocus: Boolean = true,
    /** Home shelves open to landscape on focus unless the viewer turned that off. */
    expandOnFocus: Boolean = true,
    rowScrollStates: MutableMap<String, LazyListState> = remember { mutableMapOf() },
    focusMemory: HomeFocusMemory = remember { HomeFocusMemory() },
    /** Bumped after Remove-from-CW so focus stays on the Continue Watching row. */
    continueWatchingFocusNonce: Int = 0,
) {
    val context = LocalContext.current
    val density = LocalDensity.current
    // OEM "low RAM" TV boxes still choke on simultaneous rail + landscape decode; keep expand
    // on capable devices (Onn 4K Pro etc.) and auto-disable only where Android flags it.
    val effectiveExpandOnFocus = remember(expandOnFocus, context) {
        expandOnFocus && !isLowRamTv(context)
    }
    val rowIds = state.rows.map { it.id }
    val rowFocusRequesters = remember(rowIds) { List(state.rows.size) { FocusRequester() } }
    val emptyFocusRequester = remember { FocusRequester() }
    val listState = rememberLazyListState()
    val scope = rememberCoroutineScope()
    // Focus moves run later, after rows may have changed, so they read the latest of both.
    val currentRows by rememberUpdatedState(state.rows)
    val currentRowRequesters by rememberUpdatedState(rowFocusRequesters)

    fun rememberedRowIndex(): Int =
        currentRows.indexOfFirst { it.id == focusMemory.rowId }.coerceAtLeast(0)

    suspend fun focusRow(rowIndex: Int): Boolean {
        val row = currentRows.getOrNull(rowIndex) ?: return false
        // Only force-compose a shelf that is off screen; the bring-into-view pin does the rest.
        if (listState.layoutInfo.visibleItemsInfo.none { it.index == rowIndex }) {
            listState.scrollToItem(rowIndex)
        }
        val requester = currentRowRequesters.getOrNull(rowIndex) ?: return false
        if (requester.requestFocusReliably(retries = 4)) return true
        // The remembered card can be outside the composed part of its row.
        rowScrollStates[row.id]?.scrollToItem(
            (focusMemory.posterIndexByRow[row.id] ?: 0).coerceIn(0, row.posters.lastIndex.coerceAtLeast(0)),
        )
        return requester.requestFocusReliably(retries = 6)
    }
    suspend fun focusRememberedContent(): Boolean =
        if (state.rows.isEmpty()) {
            emptyFocusRequester.requestFocusReliably(retries = 8)
        } else {
            focusRow(rememberedRowIndex())
        }

    val focusedRowIdState = remember { mutableStateOf<String?>(null) }
    var focusedPoster by remember { mutableStateOf<HomePoster?>(null) }
    val restingPoster = focusedPoster
        ?: state.rows.getOrNull(rememberedRowIndex())?.let { row ->
            row.posters.getOrNull(focusMemory.posterIndexByRow[row.id] ?: 0) ?: row.posters.firstOrNull()
        }

    val verticalWarmPixels = remember(density) { homeLandscapeArtworkSize(density.density) }
    val verticalWarmDecode = remember(verticalWarmPixels) { verticalWarmPixels.toCoilSize() }
    val verticalWarmKey = state.rows.joinToString(separator = "|") { row ->
        val entry = row.posters.firstOrNull()
        "${row.id}:${entry?.id}:${entry?.backdropUrl}"
    }
    // Warm only cards reachable by the next Up/Down press. A broad startup burst decoded dozens
    // of full-HD backdrops that focus might never visit.
    LaunchedEffect(effectiveExpandOnFocus, verticalWarmKey, focusedRowIdState.value, verticalWarmDecode) {
        if (!effectiveExpandOnFocus) return@LaunchedEffect
        val targets = homeVerticalWarmRowIndices(
            rowCount = state.rows.size,
            focusedRowIndex = state.rows.indexOfFirst { it.id == focusedRowIdState.value },
            firstCatalogRowIndex = state.rows.indexOfFirst { it.id != "continue_watching" }.coerceAtLeast(0),
        )
        val loader = context.imageLoader
        for (rowIndex in targets) {
            val row = state.rows.getOrNull(rowIndex)
                ?.takeIf { homeRowSupportsLandscape(it.id) }
                ?: continue
            val poster = row.posters.getOrNull(focusMemory.posterIndexByRow[row.id] ?: 0) ?: continue
            val url = preferCardBackdropUrl(poster.backdropUrl)
                ?.takeIf { it.isNotBlank() && it != poster.imageUrl }
                ?: continue
            if (landscapeReadyInMemory(context, poster.id, url, verticalWarmPixels)) continue
            loader.execute(
                ImageRequest.Builder(context)
                    .data(url)
                    .size(verticalWarmDecode)
                    .precision(coil3.size.Precision.EXACT)
                    .memoryCacheKey(homeBackdropMemoryCacheKey(poster.id, url, verticalWarmPixels))
                    .diskCacheKey("card-backdrop:${poster.id}:$url")
                    .build(),
            )
        }
    }

    // Once per visit: later catalog updates must not pull focus out of the side menu.
    var didRequestInitialFocus by remember { mutableStateOf(false) }
    LaunchedEffect(requestInitialFocus, state.rows.isEmpty(), state.isLoading) {
        if (!requestInitialFocus || didRequestInitialFocus) return@LaunchedEffect
        if (focusRememberedContent() && state.rows.isNotEmpty()) didRequestInitialFocus = true
    }
    LaunchedEffect(requestInitialFocus, state.rows.firstOrNull()?.id) {
        // A faster second row can load first; without this the real first row arrives above the
        // viewport and the screen opens one row down.
        if (!requestInitialFocus || focusMemory.userMoved || state.rows.isEmpty()) return@LaunchedEffect
        listState.scrollToItem(0)
        focusRow(0)
    }
    LaunchedEffect(continueWatchingFocusNonce) {
        if (continueWatchingFocusNonce <= 0) return@LaunchedEffect
        // Focusing before the tile has gone would put focus on the tile being removed.
        fun tileCount() = currentRows.firstOrNull { it.id == "continue_watching" }?.posters?.size
        val before = tileCount()
        withTimeoutOrNull(1_500) { snapshotFlow { tileCount() }.first { it != before } }
        delay(48)
        focusRow(currentRows.indexOfFirst { it.id == "continue_watching" }.coerceAtLeast(0))
    }

    CompositionLocalProvider(
        LocalBringIntoViewSpec provides rememberHomeBringIntoViewSpec(),
        LocalDpadVerticalNeighbors provides remember { DpadVerticalNeighbors() },
    ) {
        Box(
            modifier = modifier
                .fillMaxSize()
                .background(SlugYardPalette.Canvas)
                .onPreviewKeyEvent { focusMemory.userMoved = true; false },
        ) {
            HomeSpotlightArea(restingPoster, loadSpotlight, onArtworkChanged)
            Box(
                modifier = Modifier
                    .size(1.dp)
                    .focusRequester(contentFocusRequester)
                    .focusProperties {
                        // Reached only by requestFocus(); never a D-pad stop.
                        left = FocusRequester.Cancel
                        right = FocusRequester.Cancel
                        up = FocusRequester.Cancel
                        down = FocusRequester.Cancel
                    }
                    .onFocusChanged { if (it.isFocused) scope.launch { focusRememberedContent() } }
                    .focusable(),
            )
            if (state.rows.isEmpty()) {
                HomeStatusPanel(
                    isLoading = state.isLoading,
                    message = state.statusMessage,
                    onRetry = onRetry,
                    focusRequester = emptyFocusRequester,
                    onExitUp = onExitUp,
                )
            }
            LazyColumn(
                state = listState,
                modifier = Modifier
                    .fillMaxSize()
                    .padding(top = SlugYardTvMetrics.HomeSpotlightHeight)
                    .dpadRepeatThrottle(),
                // Room for the last shelf to reach the pinned position.
                contentPadding = PaddingValues(bottom = 96.dp),
            ) {
                itemsIndexed(items = state.rows, key = { _, row -> row.id }) { index, row ->
                    val isContinueWatching = row.id == "continue_watching"
                    val onUp: () -> Unit = {
                        if (index > 0) scope.launch { focusRow(index - 1) } else onExitUp()
                    }
                    val onDown: () -> Unit = {
                        if (index < state.rows.lastIndex) scope.launch { focusRow(index + 1) }
                    }
                    suspend fun prepare(target: Int) {
                        if (listState.layoutInfo.visibleItemsInfo.none { it.index == target }) {
                            listState.scrollToItem(target)
                        }
                    }
                    PosterRow(
                        row = row,
                        listState = rowScrollStates.getOrPut(row.id) { LazyListState() },
                        expandOnFocus = effectiveExpandOnFocus && !isContinueWatching,
                        onPosterSelected = onContinueWatchingSelected
                            ?.takeIf { isContinueWatching }
                            ?: onPosterSelected,
                        onPosterLongPress = onContinueWatchingLongPress?.takeIf { isContinueWatching },
                        entryFocusRequester = rowFocusRequesters[index],
                        upFocusRequester = rowFocusRequesters.getOrNull(index - 1),
                        downFocusRequester = rowFocusRequesters.getOrNull(index + 1),
                        onFocusUp = onUp,
                        onFocusDown = onDown,
                        onPrepareFocusUp = { if (index > 0) prepare(index - 1) },
                        onPrepareFocusDown = { if (index < state.rows.lastIndex) prepare(index + 1) },
                        focusedRowIdState = focusedRowIdState,
                        focusMemory = focusMemory,
                        onPosterFocused = { focusedPoster = it },
                    )
                }
            }
            state.statusMessage?.takeIf { state.rows.isNotEmpty() }?.let { message ->
                Text(
                    message,
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(20.dp)
                        .widthIn(max = 420.dp)
                        .clip(RoundedCornerShape(SlugYardTvMetrics.ButtonCornerRadius))
                        .background(SlugYardPalette.Surface.copy(alpha = 0.94f))
                        .padding(horizontal = 14.dp, vertical = 9.dp),
                    style = MaterialTheme.typography.bodyMedium,
                    color = SlugYardPalette.OnCanvasMuted,
                )
            }
        }
    }
}

/** Full-screen artwork and title facts for the highlighted poster. */
@Composable
private fun HomeSpotlightArea(
    poster: HomePoster?,
    loadSpotlight: suspend (HomePoster) -> HomeSpotlight?,
    onArtworkChanged: (String?) -> Unit,
) {
    var shown by remember { mutableStateOf<Pair<HomePoster, HomeSpotlight>?>(null) }
    LaunchedEffect(poster) {
        if (poster == null) return@LaunchedEffect
        if (shown != null) delay(HomeSpotlightSettleMs)
        val imdbLogo = titleLogoUrl(poster.parentId ?: poster.id)
        shown = poster to HomeSpotlight(logoUrl = imdbLogo)
        loadSpotlight(poster)?.let { shown = poster to it }
    }
    val context = LocalContext.current
    val backdropUrl = shown?.let { (shownPoster, spotlight) ->
        preferTvBackdropUrl(
            shownPoster.backdropUrl
                ?: spotlight.backdropUrl
                ?: titleBackdropUrl(shownPoster.parentId ?: shownPoster.id),
        )
    }
    LaunchedEffect(backdropUrl) { onArtworkChanged(backdropUrl) }
    Crossfade(targetState = backdropUrl, animationSpec = tween(260), label = "home backdrop") { url ->
        if (url != null) {
            AsyncImage(
                model = remember(url) {
                    ImageRequest.Builder(context)
                        .data(url)
                        .size(Size(1280, 720))
                        .memoryCacheKey("home-backdrop:$url")
                        .diskCacheKey("home-backdrop:$url")
                        .build()
                },
                contentDescription = null,
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Crop,
                alignment = Alignment.TopCenter,
            )
        } else {
            Box(Modifier.fillMaxSize())
        }
    }
    Box(modifier = Modifier.fillMaxSize().background(HomeSideScrim).background(HomeBottomScrim))
    Crossfade(targetState = shown, animationSpec = tween(180), label = "home title") { current ->
        val (shownPoster, spotlight) = current ?: return@Crossfade
        Column(
            modifier = Modifier
                .padding(start = HomeContentStart, top = HomeSpotlightTop)
                .width(440.dp)
                .height(SlugYardTvMetrics.HomeSpotlightHeight - HomeSpotlightTop - HomeSpotlightGap),
            // Sits on the shelf it describes, however much there is to say.
            verticalArrangement = Arrangement.Bottom,
        ) {
            TitleLogo(
                logoUrl = spotlight.logoUrl,
                title = shownPoster.title,
                modifier = Modifier.width(330.dp).height(88.dp),
            )
            Spacer(Modifier.height(14.dp))
            val facts = buildList {
                continueWatchingLabel(shownPoster)?.let(::add)
                spotlight.metadata?.replace(OpenYearRange, "$1")?.let(::add) ?: shownPoster.contentGenres?.let(::add)
                shownPoster.ratingLabel?.let { add("${shownPoster.ratingSource.orEmpty()} $it".trim()) }
            }.joinToString("  ·  ") { it.replace("   ", "  ·  ") }
            if (facts.isNotBlank()) {
                Text(
                    facts,
                    style = MaterialTheme.typography.labelLarge,
                    color = Color(0xB3FFFFFF),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(6.dp))
            }
            (shownPoster.summary ?: spotlight.summary)?.takeIf { it.isNotBlank() && !it.startsWith("Plot unknown") }?.let {
                Text(
                    it,
                    style = MaterialTheme.typography.bodyMedium,
                    color = Color(0xE6FFFFFF),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

/** "2024–" for a running show reads like a typo from the couch. */
private val OpenYearRange = Regex("""\b(\d{4})\s*[–-](?!\s*\d)""")

private val HomeSpotlightTop = 62.dp
private val HomeSpotlightGap = 16.dp

/** Eased steps; a straight fade shows a visible edge where it ends. */
private fun canvasFade(from: Float, to: Float, strongest: Float): Array<Pair<Float, Color>> =
    Array(9) { step ->
        val t = step / 8f
        val eased = t * t * (3 - 2 * t)
        (from + (to - from) * t) to SlugYardPalette.Canvas.copy(alpha = strongest * eased)
    }

private val HomeSideScrim = Brush.horizontalGradient(*canvasFade(0.62f, 0f, 0.86f).reversedArray())
private val HomeBottomScrim = Brush.verticalGradient(*canvasFade(0.18f, 0.82f, 1f))

/** "S2 E4, 31 min left" for something started, "Next: S2 E5" for the episode after a finished one. */
internal fun continueWatchingLabel(poster: HomePoster): String? {
    val episode = episodeLabel(poster.season, poster.episode)
    if (poster.nextUp) return episode?.let { "Next: $it" } ?: "Up next"
    val fraction = poster.progressFraction?.takeIf { it > 0f } ?: return null
    val minutesLeft = poster.resumePositionMs.takeIf { it > 0L }
        ?.let { ((it / fraction - it) / 60_000f).roundToInt().coerceAtLeast(1) }
    val left = minutesLeft?.let { if (it >= 60) "${it / 60}h ${it % 60}m left" else "$it min left" }
        ?: "${(fraction * 100).roundToInt()}% watched"
    return listOfNotNull(episode, left).joinToString(", ")
}

@Composable
private fun HomeStatusPanel(
    isLoading: Boolean,
    message: String?,
    onRetry: () -> Unit,
    focusRequester: FocusRequester,
    onExitUp: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(start = HomeContentStart, end = SlugYardTvMetrics.ScreenHorizontalInset)
            .onPreviewKeyEvent { event ->
                val up = event.type == KeyEventType.KeyDown && event.key == Key.DirectionUp
                if (up) onExitUp()
                up
            },
        verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
    ) {
        Text(
            when {
                isLoading -> "Loading movies and shows"
                else -> message ?: "Nothing loaded. Check your internet connection, then try again."
            },
            style = MaterialTheme.typography.headlineSmall,
            color = SlugYardPalette.OnCanvas,
            modifier = if (isLoading) Modifier.focusRequester(focusRequester).focusable() else Modifier,
        )
        if (!isLoading) {
            com.sluggyard.tv.ui.app.TvButton("Try again", onRetry, focusRequester = focusRequester)
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun PosterRow(
    row: HomeRow,
    onPosterSelected: (HomePoster) -> Unit,
    onPosterLongPress: ((HomePoster) -> Unit)? = null,
    entryFocusRequester: FocusRequester? = null,
    upFocusRequester: FocusRequester? = null,
    downFocusRequester: FocusRequester? = null,
    onFocusUp: (() -> Unit)? = null,
    onFocusDown: (() -> Unit)? = null,
    onPrepareFocusUp: (suspend () -> Unit)? = null,
    onPrepareFocusDown: (suspend () -> Unit)? = null,
    listState: LazyListState = rememberLazyListState(),
    expandOnFocus: Boolean = true,
    focusedRowIdState: MutableState<String?>? = null,
    focusMemory: HomeFocusMemory,
    onPosterFocused: (HomePoster) -> Unit,
) {
    val isContinueWatching = row.id == "continue_watching"
    val rowScope = rememberCoroutineScope()
    // Up/Down returns to the card the viewer left in each row, not to its start.
    var entryIndex by remember(row.id) { mutableIntStateOf(focusMemory.posterIndexByRow[row.id] ?: 0) }
    var focusedPosterIndex by remember(row.id) { mutableIntStateOf(-1) }
    val horizontalBringIntoViewSpec = rememberHomeHorizontalBringIntoViewSpec()
    val context = LocalContext.current
    val density = LocalDensity.current
    // Popular/Featured = Metahub ~1MB media — need a deeper warm than TMDB genre rails.
    val primaryShelf = remember(row.title) { isPrimaryHomeShelfTitle(row.title) }
    val backdropPrefetchAhead =
        if (primaryShelf) HomeBackdropPrefetchAheadPrimary else HomeBackdropPrefetchAhead
    val posterPrefetchPixels = remember(density) { homePortraitArtworkSize(density.density) }
    val posterPrefetchDecode = remember(posterPrefetchPixels) { posterPrefetchPixels.toCoilSize() }
    val landscapePrefetchPixels = remember(density) { homeLandscapeArtworkSize(density.density) }
    val landscapePrefetchDecode = remember(landscapePrefetchPixels) { landscapePrefetchPixels.toCoilSize() }
    // Landscape warming has a row-lifetime owner. The previous LaunchedEffect directly awaited
    // each decode and was cancelled on every D-pad focus change; logs showed those requests ending
    // unsuccessfully after 90-700ms, so rapid scrolling could never get ahead. Scheduled jobs are
    // children of rowScope instead: focus changes add bounded work without cancelling in-flight
    // decodes. One decode per row prevents Metahub shelves from creating a full-HD decode storm.
    val scheduledLandscapeKeys = remember(row.id) { mutableSetOf<String>() }
    val landscapeWarmSemaphore = remember(row.id) { Semaphore(permits = 1) }
    val rowOwnsFocus = focusedRowIdState?.value == row.id

    fun scheduleBackdropWarm(poster: HomePoster) {
        val url = preferCardBackdropUrl(poster.backdropUrl)
            ?.takeIf { it.isNotBlank() && it != poster.imageUrl }
            ?: return
        val requestKey = homeBackdropMemoryCacheKey(poster.id, url, landscapePrefetchPixels)
        if (landscapeReadyInMemory(context, poster.id, url, landscapePrefetchPixels)) return
        if (!scheduledLandscapeKeys.add(requestKey)) return

        rowScope.launch {
            try {
                landscapeWarmSemaphore.withPermit {
                    if (landscapeReadyInMemory(context, poster.id, url, landscapePrefetchPixels)) {
                        return@withPermit
                    }
                    context.imageLoader.execute(
                        ImageRequest.Builder(context)
                            .data(url)
                            .size(landscapePrefetchDecode)
                            .precision(coil3.size.Precision.EXACT)
                            .memoryCacheKey(requestKey)
                            .diskCacheKey("card-backdrop:${poster.id}:$url")
                            .build(),
                    )
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Throwable) {
                // Prefetch is best-effort; focused AsyncImage still owns the paint path.
            } finally {
                scheduledLandscapeKeys.remove(requestKey)
            }
        }
    }

    // Popular/Featured are loaded first. Start their leading landscape window immediately rather
    // than waiting for the first horizontal keypress; the semaphore keeps each shelf sequential.
    LaunchedEffect(row.id, row.posters, landscapePrefetchDecode, expandOnFocus, primaryShelf) {
        if (!expandOnFocus || !primaryShelf || row.posters.isEmpty()) return@LaunchedEffect
        val last = backdropPrefetchAhead.coerceAtMost(row.posters.lastIndex)
        for (index in 0..last) scheduleBackdropWarm(row.posters[index])
    }

    LaunchedEffect(row.id, focusedPosterIndex, rowOwnsFocus, row.posters, landscapePrefetchDecode, expandOnFocus) {
        if (!expandOnFocus || focusedPosterIndex < 0 || !rowOwnsFocus) return@LaunchedEffect
        val from = (focusedPosterIndex - HomeBackdropPrefetchBehind).coerceAtLeast(0)
        val to = (focusedPosterIndex + backdropPrefetchAhead).coerceAtMost(row.posters.lastIndex)
        if (from > to) return@LaunchedEffect
        // The focused AsyncImage owns the anchor request. Warm the next D-pad targets first, then
        // the one item behind for quick reversal. These jobs survive this effect's next restart.
        for (index in (focusedPosterIndex + 1)..to) scheduleBackdropWarm(row.posters[index])
        for (index in (focusedPosterIndex - 1) downTo from) scheduleBackdropWarm(row.posters[index])
    }
    // Warm a few neighbor portraits after focus settles — cheaper than landscape; fills blanks.
    LaunchedEffect(row.id, focusedPosterIndex, row.posters, posterPrefetchDecode) {
        val loader = context.imageLoader
        fun enqueuePortrait(poster: HomePoster) {
            val url = cardPosterUrl(poster.imageUrl, posterPrefetchPixels.width) ?: return
            loader.enqueue(
                ImageRequest.Builder(context)
                    .data(url)
                    .size(posterPrefetchDecode)
                    .precision(coil3.size.Precision.EXACT)
                    .memoryCacheKey(homePosterMemoryCacheKey(poster.id, url, posterPrefetchPixels))
                    .diskCacheKey("poster:${poster.id}:$url")
                    .build(),
            )
        }
        val anchor = focusedPosterIndex
        if (anchor < 0) {
            // Splash / pre-focus: warm the leading end so L→R start doesn't flash blanks.
            val to = (HomePosterWarmFirst - 1).coerceAtMost(row.posters.lastIndex)
            if (to < 0) return@LaunchedEffect
            for (i in 0..to) enqueuePortrait(row.posters[i])
            return@LaunchedEffect
        }
        delay(HomePosterPrefetchSettleMs)
        val from = (anchor - HomePosterPrefetchBehind).coerceAtLeast(0)
        val to = (anchor + HomePosterPrefetchAhead).coerceAtMost(row.posters.lastIndex)
        for (i in from..to) {
            if (i == anchor) continue
            enqueuePortrait(row.posters[i])
        }
    }
    // Visible-window portrait warm tracks L→R. Landscape warming has one owner above, keyed to
    // focusedPosterIndex; running it again from this collector duplicated every focused request.
    LaunchedEffect(
        row.id,
        row.posters,
        posterPrefetchDecode,
        listState,
    ) {
        val loader = context.imageLoader
        snapshotFlow {
            val info = listState.layoutInfo
            val visible = info.visibleItemsInfo
            if (visible.isEmpty()) {
                listState.firstVisibleItemIndex to listState.firstVisibleItemIndex
            } else {
                visible.first().index to visible.last().index
            }
        }
            .distinctUntilChanged()
            .collect { (first, last) ->
                if (row.posters.isEmpty()) return@collect
                val portraitFrom = (first - HomePosterScrollWarmBehind).coerceAtLeast(0)
                val portraitTo = (last + HomePosterScrollWarmAhead).coerceAtMost(row.posters.lastIndex)
                if (portraitFrom <= portraitTo) {
                    for (i in portraitFrom..portraitTo) {
                        val poster = row.posters[i]
                        val url = cardPosterUrl(poster.imageUrl, posterPrefetchPixels.width) ?: continue
                        loader.enqueue(
                            ImageRequest.Builder(context)
                                .data(url)
                                .size(posterPrefetchDecode)
                                .precision(coil3.size.Precision.EXACT)
                                .memoryCacheKey(homePosterMemoryCacheKey(poster.id, url, posterPrefetchPixels))
                                .diskCacheKey("poster:${poster.id}:$url")
                                .build(),
                        )
                    }
                }
            }
    }
    Column {
        Text(
            text = row.title,
            modifier = Modifier.padding(start = HomeShelfInset).height(HomeShelfTitleHeight),
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold,
            color = Color(0xD9FFFFFF),
            maxLines = 1,
        )
        Spacer(Modifier.height(SlugYardTvMetrics.ShelfTitleGap))
        CompositionLocalProvider(LocalBringIntoViewSpec provides horizontalBringIntoViewSpec) {
            LazyRow(
                state = listState,
                modifier = Modifier.fillMaxWidth(),
                contentPadding = PaddingValues(
                    start = HomeShelfInset,
                    end = SlugYardTvMetrics.ScreenHorizontalInset,
                ),
                horizontalArrangement = Arrangement.spacedBy(SlugYardTvMetrics.RowGap),
            ) {
                itemsIndexed(row.posters, key = { _, poster -> "${row.id}:${poster.id}" }) { index, poster ->
                    PosterCard(
                        poster = poster,
                        onClick = { onPosterSelected(poster) },
                        onLongClick = onPosterLongPress?.let { handler -> { handler(poster) } },
                        landscapeCard = isContinueWatching,
                        caption = if (isContinueWatching) continueWatchingLabel(poster) else null,
                        focusRequester = entryFocusRequester
                            .takeIf { index == entryIndex.coerceIn(0, row.posters.lastIndex) },
                        upFocusRequester = upFocusRequester,
                        downFocusRequester = downFocusRequester,
                        onFocusUp = onFocusUp,
                        onFocusDown = onFocusDown,
                        onPrepareFocusUp = onPrepareFocusUp,
                        onPrepareFocusDown = onPrepareFocusDown,
                        // The row starts here; Left stays put.
                        onExitLeft = StayPut.takeIf { index == 0 },
                        lockFocusRight = index == row.posters.lastIndex,
                        onFocusedChanged = { focused ->
                            if (focused) {
                                focusedPosterIndex = index
                                entryIndex = index
                                focusMemory.posterIndexByRow[row.id] = index
                                focusMemory.rowId = row.id
                                focusedRowIdState?.value = row.id
                                onPosterFocused(poster)
                            }
                        },
                        expandOnFocus = expandOnFocus,
                        cardWidth = if (isContinueWatching) {
                            SlugYardTvMetrics.ContinueCardWidth
                        } else {
                            SlugYardTvMetrics.PosterWidth
                        },
                        cardHeight = if (isContinueWatching) {
                            SlugYardTvMetrics.ContinueCardHeight
                        } else {
                            SlugYardTvMetrics.PosterHeight
                        },
                    )
                }
            }
        }
        Spacer(modifier = Modifier.height(HomeShelfTrailingGap))
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun PosterCard(
    poster: HomePoster,
    onClick: () -> Unit,
    onLongClick: (() -> Unit)? = null,
    focusRequester: FocusRequester? = null,
    upFocusRequester: FocusRequester? = null,
    downFocusRequester: FocusRequester? = null,
    onFocusUp: (() -> Unit)? = null,
    onFocusDown: (() -> Unit)? = null,
    onPrepareFocusUp: (suspend () -> Unit)? = null,
    onPrepareFocusDown: (suspend () -> Unit)? = null,
    /** First poster of a row: where Left goes. */
    onExitLeft: (() -> Unit)? = null,
    /** When true, Right does not leave the shelf into header/nav (last poster). */
    lockFocusRight: Boolean = false,
    cardWidth: Dp = SlugYardTvMetrics.PosterWidth,
    cardHeight: Dp = SlugYardTvMetrics.PosterHeight,
    showTypeBadge: Boolean = false,
    /** Grids let Compose find the card above or below; shelves route it themselves. */
    useSpatialVerticalFocus: Boolean = false,
    /** Always-landscape tile (Continue watching), with its title and [caption] underneath. */
    landscapeCard: Boolean = false,
    caption: String? = null,
    onFocusedChanged: ((Boolean) -> Unit)? = null,
    /** When false, focused cards stay portrait (search). Home uses landscape expand. */
    expandOnFocus: Boolean = true,
) {
    val interactions = remember { MutableInteractionSource() }
    val focused by interactions.collectIsFocusedAsState()
    val scope = rememberCoroutineScope()
    val dpadNeighbors = LocalDpadVerticalNeighbors.current
    // Real layout width expand so the next portrait tile is pushed, not drawn underneath.
    // Frame is ~16:9 at the row height — backdrops are 16:9; a near-square crop looked "off-center".
    val focusedWidth = if (expandOnFocus) {
        (cardHeight.value * HomePosterLandscapeAspect).dp
    } else {
        cardWidth
    }
    val context = LocalContext.current
    val density = LocalDensity.current
    val posterPixels = remember(cardWidth, cardHeight, density) {
        homePortraitArtworkSize(density.density, cardWidth.value, cardHeight.value)
    }
    val posterDecode = remember(posterPixels) { posterPixels.toCoilSize() }
    val landscapePixels = remember(cardHeight, density) {
        homeLandscapeArtworkSize(density.density, cardHeight.value)
    }
    val landscapeDecode = remember(landscapePixels) { landscapePixels.toCoilSize() }
    // Prefer true poster art for the unfocused tile — never substitute backdrop here.
    val landscapeArt = remember(poster.id, poster.backdropUrl, landscapeCard) {
        if (!landscapeCard) null
        else preferCardBackdropUrl(poster.backdropUrl ?: titleBackdropUrl(poster.parentId ?: poster.id))
    }
    var landscapeArtFailed by remember(landscapeArt) { mutableStateOf(false) }
    var smallPosterFailed by remember(poster.imageUrl) { mutableStateOf(false) }
    val posterUrl = remember(poster.id, poster.imageUrl, landscapeArt, landscapeArtFailed, smallPosterFailed, posterPixels) {
        landscapeArt?.takeUnless { landscapeArtFailed }
            ?: if (smallPosterFailed) preferLargePosterUrl(poster.imageUrl)
            else cardPosterUrl(poster.imageUrl, posterPixels.width)
    }
    val landscapeUrl = remember(poster.id, poster.backdropUrl, expandOnFocus) {
        if (!expandOnFocus) null
        else poster.backdropUrl
            ?.takeIf { it.isNotBlank() }
            ?.let { preferCardBackdropUrl(it) }
            ?.takeIf { it != posterUrl }
    }
    var landscapePainted by remember(poster.id, landscapeUrl, landscapePixels) { mutableStateOf(false) }
    // Cards passed at speed only lift; the one the viewer stops on opens.
    var rested by remember { mutableStateOf(false) }
    LaunchedEffect(focused) {
        if (focused) delay(HomeExpandRestMs)
        rested = focused
    }
    val wantsLandscape = expandOnFocus && landscapeUrl != null
    // The frame opens only once its wide picture is painted, and the picture stays until the frame
    // has closed again. The poster is always underneath, so an empty frame is never on screen.
    val artworkState = homeArtworkRenderState(
        focused = focused && rested,
        wantsLandscape = wantsLandscape,
        landscapePainted = landscapePainted,
    )
    // The frame slides open and shut; the artwork inside is laid out once at its final size, so
    // the animation moves a clip edge instead of rescaling a bitmap every frame.
    val layoutWidth by animateDpAsState(
        if (artworkState.expandLandscapeFrame) focusedWidth else cardWidth,
        tween(220, easing = TvEaseOut),
        label = "poster width",
    )
    val landscapeAlpha by animateFloatAsState(
        if (artworkState.showLandscape) 1f else 0f,
        // Opens on the wide picture at once; closes to the poster when nearly poster sized again.
        if (artworkState.showLandscape) tween(40) else tween(90, delayMillis = 100),
        label = "landscape alpha",
    )
    val landscapeMounted = wantsLandscape && (focused || layoutWidth > cardWidth)
    LaunchedEffect(landscapeMounted) { if (!landscapeMounted) landscapePainted = false }
    LaunchedEffect(focused) {
        onFocusedChanged?.invoke(focused)
    }
    // One owner for vertical exits: scroll-then-focus callbacks when provided, else FocusRequesters.
    // Do not also leave focusProperties pointing at live requesters — that double-fires with this.
    val verticalNavModifier = Modifier.onPreviewKeyEvent { event ->
        if (event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
        when (event.key) {
            Key.DirectionLeft -> {
                onExitLeft?.invoke()
                onExitLeft != null
            }
            Key.DirectionUp -> {
                when {
                    onFocusUp != null -> {
                        onFocusUp()
                        true
                    }
                    upFocusRequester != null -> {
                        upFocusRequester.requestFocus()
                        true
                    }
                    else -> false
                }
            }
            Key.DirectionDown -> {
                when {
                    onFocusDown != null -> {
                        onFocusDown()
                        true
                    }
                    downFocusRequester != null -> {
                        downFocusRequester.requestFocus()
                        true
                    }
                    else -> false
                }
            }
            else -> false
        }
    }

    val interactionModifier = Modifier.clickable(
        interactionSource = interactions,
        indication = null,
        onClick = onClick,
    )

    Column(
        modifier = verticalNavModifier
            .let { if (focusRequester != null) it.focusRequester(focusRequester) else it }
            // Cancel geometric Up/Down — verticalNavModifier owns a single move (avoids thrash).
            .then(if (useSpatialVerticalFocus) Modifier else Modifier.verticalFocusExits(up = null, down = null))
            .horizontalFocusBounds(lockLeft = onExitLeft != null, lockRight = lockFocusRight)
            .onFocusChanged { state ->
                if (state.isFocused) {
                    dpadNeighbors.up = upFocusRequester
                    dpadNeighbors.down = downFocusRequester
                    dpadNeighbors.upBringIntoView = onPrepareFocusUp
                    dpadNeighbors.downBringIntoView = onPrepareFocusDown
                } else if (
                    dpadNeighbors.up == upFocusRequester &&
                    dpadNeighbors.down == downFocusRequester
                ) {
                    dpadNeighbors.up = null
                    dpadNeighbors.down = null
                    dpadNeighbors.upBringIntoView = null
                    dpadNeighbors.downBringIntoView = null
                }
            }
            .zIndex(if (focused) 1f else 0f)
            .width(layoutWidth)
            .semantics {
                contentDescription = buildString {
                    append(poster.title)
                    caption?.let { append(". $it") }
                    if (onLongClick != null) {
                        append(". Hold Select or press Menu for more options")
                    }
                }
                role = Role.Button
            }
            .then(
                if (onLongClick != null) {
                    Modifier.selectOrHold(onSelect = onClick, onHold = onLongClick)
                } else {
                    Modifier
                },
            )
            .then(interactionModifier),
    ) {
        Box(
            modifier = Modifier
                .size(width = layoutWidth, height = cardHeight)
                .tvLift(
                    focused,
                    RoundedCornerShape(SlugYardTvMetrics.CardCornerRadius),
                    // A card that opens already stands out by its width.
                    scale = if (wantsLandscape) 1.05f else 1.09f,
                )
                .background(SlugYardPalette.SurfaceElevated),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                poster.title,
                modifier = Modifier.padding(12.dp),
                style = MaterialTheme.typography.labelLarge,
                color = SlugYardPalette.OnCanvasMuted,
                textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                maxLines = 4,
                overflow = TextOverflow.Ellipsis,
            )
            if (posterUrl != null) {
                composeKey(poster.id, posterUrl) {
                    var posterReloadToken by remember(poster.id, posterUrl) { mutableIntStateOf(0) }
                    val posterRequest = remember(poster.id, posterUrl, posterDecode, posterReloadToken) {
                        val cacheKey = homePosterMemoryCacheKey(poster.id, posterUrl, posterPixels)
                        ImageRequest.Builder(context)
                            .data(posterUrl)
                            .size(posterDecode)
                            .precision(coil3.size.Precision.EXACT)
                            .memoryCacheKey(cacheKey)
                            .diskCacheKey("poster:${poster.id}:$posterUrl")
                            .build()
                    }
                    AsyncImage(
                        model = posterRequest,
                        contentDescription = null,
                        modifier = Modifier
                            .requiredSize(cardWidth, cardHeight)
                            .graphicsLayer {
                                // Covers the frame at any width while the wide picture fades.
                                val cover = (layoutWidth / cardWidth).coerceAtLeast(1f)
                                scaleX = cover
                                scaleY = cover
                            },
                        contentScale = ContentScale.Crop,
                        alignment = Alignment.Center,
                        onError = {
                            if (landscapeArt != null && !landscapeArtFailed) {
                                landscapeArtFailed = true
                                return@AsyncImage
                            }
                            if (!smallPosterFailed) {
                                smallPosterFailed = true
                                return@AsyncImage
                            }
                            val token = posterReloadToken
                            if (token >= HomePosterRetryMax) return@AsyncImage
                            scope.launch {
                                delay(HomePosterRetryDelayMs)
                                if (posterReloadToken == token) posterReloadToken = token + 1
                            }
                        },
                    )
                }
            } else if (!poster.backdropUrl.isNullOrBlank() && !expandOnFocus) {
                val fallbackUrl = remember(poster.id, poster.backdropUrl) {
                    preferLargePosterUrl(poster.backdropUrl)
                }
                if (fallbackUrl != null) {
                    var fallbackReloadToken by remember(poster.id, fallbackUrl) { mutableIntStateOf(0) }
                    val fallbackRequest = remember(poster.id, fallbackUrl, posterDecode, fallbackReloadToken) {
                        ImageRequest.Builder(context)
                            .data(fallbackUrl)
                            .size(posterDecode)
                            .precision(coil3.size.Precision.EXACT)
                            .memoryCacheKey(homePosterFallbackMemoryCacheKey(poster.id, fallbackUrl, posterPixels))
                            .build()
                    }
                    AsyncImage(
                        model = fallbackRequest,
                        contentDescription = null,
                        modifier = Modifier.size(cardWidth, cardHeight).align(Alignment.Center),
                        contentScale = ContentScale.Crop,
                        onError = {
                            val token = fallbackReloadToken
                            if (token >= HomePosterRetryMax) return@AsyncImage
                            scope.launch {
                                delay(HomePosterRetryDelayMs)
                                if (fallbackReloadToken == token) fallbackReloadToken = token + 1
                            }
                        },
                    )
                }
            }
            // Landscape mounts only while focused. Prefetch warms Coil memory for neighbors;
            // keeping a hidden AsyncImage on every composed tile was a major Up/Down cost
            // (N shelves × M cards × dual decode pipelines on mid-range TV SOCs).
            if (landscapeMounted) {
                val activeLandscapeUrl = checkNotNull(landscapeUrl)
                composeKey(poster.id, activeLandscapeUrl) {
                    var landscapeReloadToken by remember(poster.id, activeLandscapeUrl) { mutableIntStateOf(0) }
                    val landscapeRequest = remember(
                        poster.id,
                        activeLandscapeUrl,
                        landscapeDecode,
                        landscapeReloadToken,
                    ) {
                        val cacheKey = homeBackdropMemoryCacheKey(poster.id, activeLandscapeUrl, landscapePixels)
                        ImageRequest.Builder(context)
                            .data(activeLandscapeUrl)
                            .size(landscapeDecode)
                            // EXACT: INEXACT reuses tiny/wrong scales → soft mush under Crop.
                            .precision(coil3.size.Precision.EXACT)
                            .memoryCacheKey(cacheKey)
                            .diskCacheKey("card-backdrop:${poster.id}:$activeLandscapeUrl")
                            .build()
                    }
                    AsyncImage(
                        model = landscapeRequest,
                        contentDescription = null,
                        modifier = Modifier
                            .requiredSize(focusedWidth, cardHeight)
                            .alpha(landscapeAlpha),
                        contentScale = ContentScale.Crop,
                        alignment = Alignment.Center,
                        onSuccess = {
                            landscapePainted = true
                        },
                        onError = {
                            landscapePainted = false
                            val token = landscapeReloadToken
                            if (token >= HomePosterRetryMax) return@AsyncImage
                            scope.launch {
                                delay(HomePosterRetryDelayMs)
                                if (focused && landscapeReloadToken == token) {
                                    landscapeReloadToken = token + 1
                                }
                            }
                        },
                    )
                }
            }
            if (showTypeBadge) {
                contentTypeLabel(poster.contentType)?.let { typeLabel ->
                    Box(
                        modifier = Modifier
                            .align(Alignment.TopStart)
                            .padding(8.dp)
                            .clip(RoundedCornerShape(3.dp))
                            .background(SlugYardPalette.Canvas.copy(alpha = 0.82f))
                            .padding(horizontal = 6.dp, vertical = 2.dp),
                    ) {
                        Text(
                            typeLabel,
                            style = MaterialTheme.typography.labelSmall,
                            color = SlugYardPalette.OnCanvas,
                            fontWeight = FontWeight.Medium,
                        )
                    }
                }
            }
            poster.progressFraction?.let { progress ->
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .padding(8.dp)
                        .fillMaxWidth()
                        .height(4.dp)
                        .clip(RoundedCornerShape(2.dp))
                        .background(Color.White.copy(alpha = 0.34f)),
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(progress.coerceIn(0f, 1f))
                            .fillMaxHeight()
                            .background(SlugYardPalette.Accent),
                    )
                }
            }
        }
        if (landscapeCard) {
            Spacer(Modifier.height(11.dp))
            Text(
                poster.title,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.SemiBold,
                color = SlugYardPalette.OnCanvas,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                caption.orEmpty(),
                style = MaterialTheme.typography.labelMedium,
                color = SlugYardPalette.OnCanvasMuted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/**
 * True when the exact landscape bitmap is still present in Coil's memory cache.
 *
 * The request uses a custom size-aware `memoryCacheKey("card-backdrop:…:WxH")`, which Coil uses
 * verbatim as the `MemoryCache.Key`. Probing the cache at reveal time — instead of trusting the
 * row prefetcher's completion flag — is what closes the eviction race: a prefetch can succeed
 * and then be evicted under memory pressure before the neighbor gains focus.
 */
private fun landscapeReadyInMemory(
    context: android.content.Context,
    posterId: String,
    url: String,
    size: HomeArtworkPixelSize,
): Boolean =
    context.imageLoader.memoryCache?.get(
        MemoryCache.Key(homeBackdropMemoryCacheKey(posterId, url, size)),
    ) != null
