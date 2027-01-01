package com.sluggyard.tv.ui.app.search

import android.app.Activity
import android.content.Intent
import android.os.SystemClock
import android.speech.RecognizerIntent
import com.sluggyard.tv.ui.design.glassPanel
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Icon
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.Icons
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.key.utf16CodePoint
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.sluggyard.tv.core.logging.ExperimentalDiagnostics
import com.sluggyard.tv.ui.app.TvButton
import com.sluggyard.tv.ui.app.home.HomePoster
import com.sluggyard.tv.ui.app.home.PosterCard
import com.sluggyard.tv.ui.app.requestFocusReliably
import com.sluggyard.tv.ui.design.SlugYardPalette
import com.sluggyard.tv.ui.design.SlugYardTvMetrics
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow

/** How long to let typing settle before firing a query, so every keystroke does not fan out a
 * request across every enabled addon search catalog. */
private const val SEARCH_DEBOUNCE_MS = 280L
private const val KeyColumns = 6
private val KeyGap = 4.dp
private val KeyWidth = 38.dp
private val KeyRows = ("abcdefghijklmnopqrstuvwxyz0123456789").chunked(KeyColumns)

sealed interface SearchResultState {
    data object Idle : SearchResultState
    data object Loading : SearchResultState
    data class Loaded(val posters: List<HomePoster>) : SearchResultState
    data class Error(val message: String) : SearchResultState
}

/** What was typed and found. Outlives the screen so Back from a title returns to the results. */
class SearchSession {
    var query by mutableStateOf("")
    var resultState: SearchResultState by mutableStateOf(SearchResultState.Idle)
    internal var lastKey by mutableStateOf("a")
    internal var loadedQuery: String? = null
    internal var activeRow: String? = null
    internal val indexByRow = mutableMapOf<String, Int>()
    internal var returnToResults = false
}

/**
 * Keyboard on the left, live results on the right: a row of movies and a row of shows, both in view. The keyboard is part of the screen because a
 * system keyboard would cover the results and take over the D-pad. A connected keyboard and the
 * remote's microphone type into the same query.
 */
@Composable
fun SearchScreen(
    session: SearchSession,
    search: (String) -> Flow<List<HomePoster>>,
    onPosterSelected: (HomePoster) -> Unit,
    contentFocusRequester: FocusRequester,
    onExitUp: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var query by session::query
    var resultState by session::resultState
    var retryNonce by remember { mutableStateOf(0) }
    var lastKey by session::lastKey
    var resultsFocused by remember { mutableStateOf(false) }
    val resultsFocusRequester = remember { FocusRequester() }
    val context = LocalContext.current

    val voiceIntent = remember {
        Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            .putExtra(RecognizerIntent.EXTRA_PROMPT, "Say a movie or show")
    }
    var dictating by remember { mutableStateOf(false) }
    if (dictating) {
        DictationDialog(
            onDone = { spoken ->
                spoken.trim().lowercase().takeIf(String::isNotEmpty)?.let { query = it }
                dictating = false
            },
            onDismiss = { dictating = false },
        )
    }
    val voiceAvailable = remember { voiceIntent.resolveActivity(context.packageManager) != null }
    val voiceLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            result.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()
                ?.let { query = it.lowercase() }
        }
    }

    LaunchedEffect(Unit) {
        val returning = session.returnToResults
        session.returnToResults = false
        if (returning && resultsFocusRequester.requestFocusReliably(retries = 10)) return@LaunchedEffect
        contentFocusRequester.requestFocusReliably(retries = 8)
    }

    LaunchedEffect(query, retryNonce) {
        val trimmed = query.trim()
        if (trimmed.isBlank()) {
            resultState = SearchResultState.Idle
            session.loadedQuery = null
            return@LaunchedEffect
        }
        if (trimmed == session.loadedQuery && resultState is SearchResultState.Loaded) return@LaunchedEffect
        // The results are about to be replaced; the cursor cannot stay on them.
        if (resultsFocused) contentFocusRequester.requestFocusReliably()
        session.activeRow = null
        session.indexByRow.clear()
        // Earlier results stay up while the next ones load, so typing never blanks the screen.
        if (resultState !is SearchResultState.Loaded) resultState = SearchResultState.Loading
        delay(SEARCH_DEBOUNCE_MS)
        val startedAt = SystemClock.elapsedRealtime()
        ExperimentalDiagnostics.event(
            "search",
            "request_started",
            mapOf(
                "queryLength" to trimmed.length,
                "queryHash" to trimmed.hashCode().toUInt().toString(16),
                "retry" to retryNonce,
            ),
        )
        try {
            var posters = emptyList<HomePoster>()
            search(trimmed).collect {
                posters = it
                resultState = SearchResultState.Loaded(it)
            }
            resultState = SearchResultState.Loaded(posters)
            session.loadedQuery = trimmed
            ExperimentalDiagnostics.event(
                "search",
                "request_completed",
                mapOf(
                    "durationMs" to SystemClock.elapsedRealtime() - startedAt,
                    "resultCount" to posters.size,
                    "queryLength" to trimmed.length,
                ),
            )
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Throwable) {
            resultState = SearchResultState.Error("Search could not load. Check your connection and try again.")
            ExperimentalDiagnostics.failure(
                "search",
                "request_failed",
                failure,
                *mapOf(
                    "durationMs" to SystemClock.elapsedRealtime() - startedAt,
                    "queryLength" to trimmed.length,
                ).toList().toTypedArray(),
            )
        }
    }

    val loadedPosters = (resultState as? SearchResultState.Loaded)?.posters.orEmpty()
    val hasRightTarget = loadedPosters.isNotEmpty() || resultState is SearchResultState.Error

    fun press(key: String) {
        query = when (key) {
            "Space" -> if (query.isBlank()) query else "$query "
            "Delete" -> query.dropLast(1)
            "Clear" -> ""
            else -> query + key
        }
        ExperimentalDiagnostics.event("search", "query_changed", mapOf("queryLength" to query.length))
    }

    Row(
        modifier = modifier
            .fillMaxSize()
            .background(SlugYardPalette.Canvas)
            .onPreviewKeyEvent { event ->
                if (event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                val typed = event.utf16CodePoint.takeIf { it in 32..0xFFFF }?.toChar()
                when {
                    event.key == Key.Backspace -> { press("Delete"); true }
                    typed == ' ' -> { press("Space"); true }
                    typed != null && typed.isLetterOrDigit() -> { press(typed.lowercase()); true }
                    else -> false
                }
            }
            .padding(start = SlugYardTvMetrics.ScreenHorizontalInset, top = SlugYardTvMetrics.TopBarContentTop),
    ) {
        Column(modifier = Modifier.width(KeyWidth * KeyColumns + KeyGap * (KeyColumns - 1))) {
            Row(Modifier.fillMaxWidth().height(40.dp), verticalAlignment = Alignment.CenterVertically) {
              Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    query.ifEmpty { "Search" },
                    style = MaterialTheme.typography.displaySmall,
                    color = if (query.isEmpty()) SlugYardPalette.OnCanvasMuted else SlugYardPalette.OnCanvas,
                    maxLines = 1,
                    overflow = TextOverflow.StartEllipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                Box(
                    Modifier.padding(start = 3.dp).width(2.dp).height(28.dp).background(SlugYardPalette.Accent),
                )
              }
                MicButton(
                    onClick = {
                        // Fire TV has no voice app to call; its own keyboard takes dictation instead.
                        val opened = voiceAvailable && runCatching { voiceLauncher.launch(voiceIntent) }.isSuccess
                        if (!opened) dictating = true
                    },
                    onExitRight = { if (hasRightTarget) runCatching { resultsFocusRequester.requestFocus() } },
                )
            }
            Spacer(Modifier.height(18.dp))

            @Composable
            fun SearchKey(label: String, width: Dp, firstInRow: Boolean, lastInRow: Boolean, onPress: () -> Unit = { press(label) }) {
                val interaction = remember { MutableInteractionSource() }
                val focused by interaction.collectIsFocusedAsState()
                Box(
                    modifier = Modifier
                        .then(if (label == lastKey) Modifier.focusRequester(contentFocusRequester) else Modifier)
                        .onFocusChanged { if (it.isFocused) lastKey = label }
                        .onPreviewKeyEvent { event ->
                            if (event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                            when {
                                event.key == Key.DirectionLeft && firstInRow -> true
                                event.key == Key.DirectionRight && lastInRow -> {
                                    if (hasRightTarget) runCatching { resultsFocusRequester.requestFocus() }
                                    true
                                }
                                else -> false
                            }
                        }
                        .size(width, 38.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(if (focused) SlugYardPalette.FocusRing else Color.White.copy(alpha = 0.07f))
                        .clickable(interactionSource = interaction, indication = null, onClick = onPress)
                        .semantics { contentDescription = label; role = Role.Button },
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        label,
                        style = if (label.length == 1) {
                            MaterialTheme.typography.titleMedium
                        } else {
                            MaterialTheme.typography.labelLarge
                        },
                        fontWeight = FontWeight.SemiBold,
                        color = if (focused) SlugYardPalette.OnFocus else SlugYardPalette.OnCanvas,
                    )
                }
            }

            Column(verticalArrangement = Arrangement.spacedBy(KeyGap)) {
                KeyRows.forEach { row ->
                    Row(horizontalArrangement = Arrangement.spacedBy(KeyGap)) {
                        row.forEachIndexed { index, char ->
                            SearchKey(char.toString(), KeyWidth, index == 0, index == row.lastIndex)
                        }
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(KeyGap)) {
                    val wide = KeyWidth * 2 + KeyGap
                    SearchKey("Space", wide, firstInRow = true, lastInRow = false)
                    SearchKey("Delete", wide, firstInRow = false, lastInRow = false)
                    SearchKey("Clear", wide, firstInRow = false, lastInRow = true)
                }
            }
        }
        Spacer(Modifier.width(26.dp))
        Box(modifier = Modifier.fillMaxSize().onFocusChanged { resultsFocused = it.hasFocus }) {
            when (val state = resultState) {
                SearchResultState.Idle -> SearchMessage("Results appear here as you type.")
                SearchResultState.Loading -> CircularProgressIndicator(
                    color = SlugYardPalette.OnCanvasMuted,
                    strokeWidth = 3.dp,
                    modifier = Modifier.padding(8.dp).size(32.dp),
                )
                is SearchResultState.Error -> Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                    SearchMessage(state.message)
                    TvButton("Try again", { retryNonce++ }, focusRequester = resultsFocusRequester)
                }
                is SearchResultState.Loaded -> if (state.posters.isEmpty()) {
                    SearchMessage("Nothing found for \"${query.trim()}\". Try fewer letters.")
                } else {
                    SearchResultRows(
                        posters = state.posters,
                        session = session,
                        entryFocusRequester = resultsFocusRequester,
                        onExitLeft = { runCatching { contentFocusRequester.requestFocus() } },
                        onExitUp = onExitUp,
                        onPosterSelected = { poster ->
                            ExperimentalDiagnostics.event(
                                "search",
                                "result_selected",
                                mapOf("contentType" to poster.contentType, "hasAddon" to (poster.addonId != null)),
                            )
                            session.returnToResults = true
                            onPosterSelected(poster)
                        },
                    )
                }
            }
        }
    }
}

@Composable
private fun MicButton(onClick: () -> Unit, onExitRight: () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    Box(
        modifier = Modifier
            .onPreviewKeyEvent { event ->
                when {
                    event.type != KeyEventType.KeyDown -> false
                    event.key == Key.DirectionRight -> { onExitRight(); true }
                    event.key == Key.DirectionLeft -> true
                    else -> false
                }
            }
            .size(38.dp)
            .clip(CircleShape)
            .background(if (focused) SlugYardPalette.FocusRing else SlugYardPalette.Control)
            .clickable(interactionSource = interaction, indication = null, onClick = onClick)
            .semantics { contentDescription = "Search by voice"; role = Role.Button },
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            Icons.Rounded.Mic,
            contentDescription = null,
            tint = if (focused) SlugYardPalette.OnFocus else SlugYardPalette.OnCanvas,
            modifier = Modifier.size(21.dp),
        )
    }
}

/** The system keyboard, for its microphone. */
@Composable
private fun DictationDialog(onDone: (String) -> Unit, onDismiss: () -> Unit) {
    // Starts empty: what is said replaces the old search instead of being added to it.
    var text by remember { mutableStateOf("") }
    val field = remember { FocusRequester() }
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        LaunchedEffect(Unit) { field.requestFocusReliably(retries = 10) }
        Column(
            modifier = Modifier
                .width(520.dp)
                .glassPanel(RoundedCornerShape(SlugYardTvMetrics.SheetCornerRadius))
                .padding(26.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Text("Say a movie or show", style = MaterialTheme.typography.headlineSmall, color = SlugYardPalette.OnCanvas)
            OutlinedTextField(
                value = text,
                onValueChange = { text = it },
                singleLine = true,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { onDone(text) }),
                modifier = Modifier.fillMaxWidth().focusRequester(field),
            )
            Text(
                "Use the microphone on the keyboard or your remote, or type.",
                style = MaterialTheme.typography.bodyMedium,
                color = SlugYardPalette.OnCanvasMuted,
            )
        }
    }
}

private fun HomePoster.isMovie(): Boolean = contentType?.lowercase() in setOf("movie", "movies", "film", "films")

@Composable
private fun SearchResultRows(
    posters: List<HomePoster>,
    session: SearchSession,
    entryFocusRequester: FocusRequester,
    onExitLeft: () -> Unit,
    onExitUp: () -> Unit,
    onPosterSelected: (HomePoster) -> Unit,
) {
    val rows = remember(posters) {
        val (movies, shows) = posters.partition(HomePoster::isMovie)
        listOf("Movies" to movies, "TV Shows" to shows).filter { it.second.isNotEmpty() }
    }
    val requesters = remember { mutableMapOf<String, FocusRequester>() }
    var activeRow by remember { mutableStateOf(session.activeRow) }
    val entryRow = rows.firstOrNull { it.first == activeRow }?.first ?: rows.first().first
    fun moveTo(index: Int) {
        rows.getOrNull(index)?.let { runCatching { requesters[it.first]?.requestFocus() } }
    }
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        rows.forEachIndexed { rowIndex, (title, items) ->
            key(title) {
                var entryIndex by remember { mutableIntStateOf(session.indexByRow[title] ?: 0) }
                // New results start over from their first poster.
                LaunchedEffect(session.indexByRow.isEmpty(), items.firstOrNull()?.id) {
                    if (title !in session.indexByRow) entryIndex = 0
                }
                val rowRequester = remember { requesters.getOrPut(title) { FocusRequester() } }
                val entry = entryIndex.coerceIn(0, items.lastIndex)
                Text(
                    title,
                    modifier = Modifier.padding(start = 10.dp).height(22.dp),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = Color(0xD9FFFFFF),
                )
                LazyRow(
                    state = rememberLazyListState(initialFirstVisibleItemIndex = entry),
                    contentPadding = PaddingValues(start = 10.dp, end = SlugYardTvMetrics.ScreenHorizontalInset, top = 8.dp, bottom = 10.dp),
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    itemsIndexed(items, key = { _, poster -> "${poster.contentType}:${poster.id}" }) { index, poster ->
                        PosterCard(
                            poster = poster,
                            onClick = { onPosterSelected(poster) },
                            expandOnFocus = false,
                            focusRequester = when {
                                index != entry -> null
                                title == entryRow -> entryFocusRequester.also { requesters[title] = it }
                                else -> rowRequester.also { requesters[title] = it }
                            },
                            onFocusUp = { if (rowIndex == 0) onExitUp() else moveTo(rowIndex - 1) },
                            onFocusDown = { moveTo(rowIndex + 1) },
                            onExitLeft = onExitLeft.takeIf { index == 0 },
                            lockFocusRight = index == items.lastIndex,
                            onFocusedChanged = { focused ->
                                if (focused) {
                                    entryIndex = index
                                    activeRow = title
                                    session.activeRow = title
                                    session.indexByRow[title] = index
                                }
                            },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SearchMessage(message: String) {
    Text(
        message,
        modifier = Modifier.padding(top = 6.dp, end = 48.dp),
        style = MaterialTheme.typography.titleMedium,
        color = SlugYardPalette.OnCanvasMuted,
    )
}
