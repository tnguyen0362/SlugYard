package com.sluggyard.tv.ui.app.streams

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.sluggyard.tv.core.streamresolution.StreamCacheState
import com.sluggyard.tv.domain.model.StreamBadge
import com.sluggyard.tv.ui.app.TvButton
import com.sluggyard.tv.ui.app.requestFocusReliably
import com.sluggyard.tv.ui.components.StreamBadgeChips
import com.sluggyard.tv.ui.design.SlugYardPalette
import com.sluggyard.tv.ui.design.SlugYardTvMetrics

data class StreamCandidate(
    val id: String,
    val title: String,
    val sourceLabel: String,
    val detailLabel: String?,
    val cacheState: StreamCacheState,
    val directUrl: String? = null,
    val infoHash: String? = null,
    val fileIndex: Int? = null,
    val metadataText: String? = null,
    val videoSizeBytes: Long? = null,
    val seeders: Int? = null,
    val filename: String? = null,
    val streamDescription: String? = null,
    val bingeGroup: String? = null,
    val videoHash: String? = null,
    val requestHeaders: Map<String, String> = emptyMap(),
    val trackers: List<String> = emptyList(),
    val badges: List<StreamBadge> = emptyList(),
)

sealed interface StreamGroupState {
    data object Loading : StreamGroupState
    data object Empty : StreamGroupState
    data class Error(val message: String) : StreamGroupState
    data class Content(val streams: List<StreamCandidate>) : StreamGroupState
}

data class StreamGroup(
    val addonId: String,
    val addonName: String,
    val state: StreamGroupState,
)

/** Rows of the Versions list, in reading order. */
internal sealed interface VersionRow {
    val key: String

    data class Heading(val title: String) : VersionRow {
        override val key = "heading:$title"
    }

    data class Version(val stream: StreamCandidate, override val key: String) : VersionRow
}

/**
 * Every source, grouped by what matters to the viewer: whether it plays now, then quality. Keys
 * never include position, because sources keep arriving while the viewer is already on a row; a
 * positional key would dispose that row and drop focus.
 */
internal fun versionRows(groups: List<StreamGroup>): List<VersionRow> {
    val seen = HashMap<String, Int>()
    val versions = groups.flatMap { group ->
        (group.state as? StreamGroupState.Content)?.streams.orEmpty().map { stream ->
            val base = "${group.addonId}:${stream.id}"
            val count = seen.merge(base, 1, Int::plus) ?: 1
            VersionRow.Version(stream, if (count == 1) base else "$base~$count")
        }
    }.sortedWith(
        compareByDescending<VersionRow.Version> { StreamPresentation.qualityRank(it.stream) }
            .thenByDescending { it.stream.videoSizeBytes ?: 0L },
    )
    val (ready, later) = versions.partition {
        it.stream.cacheState == StreamCacheState.CACHED || it.stream.cacheState == StreamCacheState.NOT_APPLICABLE
    }
    return buildList {
        if (ready.isNotEmpty()) {
            add(VersionRow.Heading("Ready to play"))
            addAll(ready)
        }
        if (later.isNotEmpty()) {
            add(VersionRow.Heading("May need to download first"))
            addAll(later)
        }
    }
}

@Composable
fun StreamsScreen(
    title: String,
    groups: List<StreamGroup>,
    onStreamSelected: (StreamCandidate) -> Unit,
    onBack: () -> Unit,
    contentFocusRequester: FocusRequester? = null,
    filtersEmptiedList: Boolean = false,
    modifier: Modifier = Modifier,
) {
    BackHandler(enabled = true, onBack = onBack)
    val backFocusRequester = remember { FocusRequester() }
    val localFirstFocusRequester = remember { FocusRequester() }
    val firstFocusRequester = contentFocusRequester ?: localFirstFocusRequester
    val listState = rememberLazyListState()
    val rows = remember(groups) { versionRows(groups) }
    val firstVersionIndex = rows.indexOfFirst { it is VersionRow.Version }
    val loading = groups.isEmpty() || groups.any { it.state is StreamGroupState.Loading }
    var seededFocus by remember(title) { mutableStateOf(false) }

    LaunchedEffect(firstVersionIndex >= 0, loading) {
        if (seededFocus) return@LaunchedEffect
        if (firstVersionIndex >= 0) {
            listState.scrollToItem(0)
            seededFocus = firstFocusRequester.requestFocusReliably(retries = 8)
        } else {
            backFocusRequester.requestFocusReliably(retries = 8)
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(SlugYardPalette.Canvas)
            .padding(start = SlugYardTvMetrics.ScreenHorizontalInset, top = 30.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(end = SlugYardTvMetrics.ScreenHorizontalInset),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text("Versions", style = MaterialTheme.typography.displaySmall, color = SlugYardPalette.OnCanvas)
                Text(
                    when {
                        loading -> "$title. Still looking, more may appear."
                        else -> "$title. You rarely need this: Play picks the best one for you."
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = SlugYardPalette.OnCanvasMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            TvButton("Back", onBack, focusRequester = backFocusRequester)
        }
        if (rows.isEmpty() && !loading) {
            val errors = groups.mapNotNull { (it.state as? StreamGroupState.Error)?.message }
            Text(
                when {
                    filtersEmptiedList ->
                        "Your quality limits hide every version of this. Change them in Settings, Picture and sound."
                    errors.isNotEmpty() -> "The sources could not be reached. Go back and try again in a minute."
                    else -> "No version of this has been found yet."
                },
                modifier = Modifier.padding(top = 40.dp, end = 80.dp),
                style = MaterialTheme.typography.titleMedium,
                color = SlugYardPalette.OnCanvasMuted,
            )
        }
        LazyColumn(
            state = listState,
            modifier = Modifier.weight(1f).fillMaxWidth().padding(top = 14.dp).focusGroup(),
            contentPadding = PaddingValues(end = SlugYardTvMetrics.ScreenHorizontalInset, bottom = 40.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            itemsIndexed(rows, key = { _, row -> row.key }) { index, row ->
                when (row) {
                    is VersionRow.Heading -> Text(
                        row.title,
                        modifier = Modifier.padding(start = 14.dp, top = 10.dp, bottom = 4.dp),
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold,
                        color = SlugYardPalette.OnCanvasMuted,
                    )
                    is VersionRow.Version -> VersionItem(
                        stream = row.stream,
                        focusRequester = firstFocusRequester.takeIf { index == firstVersionIndex },
                        onClick = { onStreamSelected(row.stream) },
                    )
                }
            }
        }
    }
}

/** clickable owns focus: no stacked focusable() or key handlers that can swallow DPAD_CENTER. */
@Composable
internal fun VersionItem(
    stream: StreamCandidate,
    onClick: () -> Unit,
    focusRequester: FocusRequester? = null,
    modifier: Modifier = Modifier,
    /** Width of the quality column; narrower in the player's side sheet. */
    qualityWidth: Dp = 170.dp,
) {
    val interaction = remember(stream.id) { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val muted = if (focused) SlugYardPalette.OnFocusMuted else SlugYardPalette.OnCanvasMuted
    val quality = StreamPresentation.qualityLabel(stream) ?: "Unknown quality"
    val facts = listOfNotNull(
        StreamPresentation.audioLayoutHint(stream),
        StreamPresentation.languageHint(stream),
        stream.videoSizeBytes?.takeIf { it > 0L }?.let(StreamPresentation::formatFileSize),
        stream.seeders?.takeIf { it > 0 }?.let { "$it seeds" },
        stream.sourceLabel.takeIf { it.isNotBlank() },
    ).joinToString(", ")
    Row(
        modifier = modifier
            .fillMaxWidth()
            .then(focusRequester?.let { Modifier.focusRequester(it) } ?: Modifier)
            .clip(RoundedCornerShape(SlugYardTvMetrics.SettingsRowRadius))
            .background(if (focused) SlugYardPalette.FocusRing else Color.Transparent)
            .clickable(interactionSource = interaction, indication = null, onClick = onClick)
            .semantics {
                contentDescription = "$quality. $facts. ${stream.title}"
                role = Role.Button
            }
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            quality,
            modifier = Modifier.width(qualityWidth),
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold,
            color = if (focused) SlugYardPalette.OnFocus else SlugYardPalette.OnCanvas,
        )
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(facts, style = MaterialTheme.typography.bodyMedium, color = muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                stream.title,
                style = MaterialTheme.typography.labelMedium,
                color = muted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (stream.badges.isNotEmpty()) {
                StreamBadgeChips(
                    badges = stream.badges,
                    fileSizeBytes = stream.videoSizeBytes,
                    showFileSizeBadge = false,
                    focused = focused,
                    // The badge artwork is white; give it something dark to sit on.
                    modifier = if (focused) {
                        Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .background(SlugYardPalette.OnFocus)
                            .padding(horizontal = 6.dp, vertical = 3.dp)
                    } else {
                        Modifier
                    },
                )
            }
        }
        Spacer(Modifier.width(16.dp))
        Text(
            when (stream.cacheState) {
                StreamCacheState.CACHED, StreamCacheState.NOT_APPLICABLE -> "Ready"
                StreamCacheState.NOT_CACHED -> "Downloads first"
                StreamCacheState.CHECKING -> "Checking"
                StreamCacheState.UNKNOWN -> "Not sure"
            },
            style = MaterialTheme.typography.labelLarge,
            color = muted,
        )
    }
}
