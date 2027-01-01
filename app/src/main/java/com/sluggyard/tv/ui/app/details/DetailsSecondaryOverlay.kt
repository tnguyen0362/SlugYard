package com.sluggyard.tv.ui.app.details

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.unit.dp
import com.sluggyard.tv.ui.app.TvButton
import com.sluggyard.tv.ui.app.home.HomePoster
import com.sluggyard.tv.ui.app.home.PosterCard
import com.sluggyard.tv.ui.app.requestFocusReliably
import com.sluggyard.tv.ui.design.SlugYardPalette
import com.sluggyard.tv.ui.design.SlugYardTvMetrics
import com.sluggyard.tv.ui.design.glassPanel

/** Prefer a real episode name over generic "Episode N" addon placeholders. */
internal fun DetailsEpisode.resolvedDisplayTitle(): String {
    val raw = title.trim()
    val generic = raw.isBlank() || raw.matches(Regex("""(?i)^episode\s*\d+$"""))
    if (!generic) return raw
    val fromDescription = description
        ?.lineSequence()
        ?.map { it.trim() }
        ?.firstOrNull { it.isNotBlank() }
        ?.take(96)
    return fromDescription ?: raw.ifBlank { "Episode $displayNumber" }
}

private const val RelatedColumns = 4

/** Recommendations in a side sheet, so the title stays visible behind it. */
@Composable
internal fun DetailsRelatedOverlay(
    related: List<DetailsRelatedPoster>,
    relatedLoading: Boolean,
    onDismiss: () -> Unit,
    onRelatedSelected: (DetailsRelatedPoster) -> Unit,
    modifier: Modifier = Modifier,
) {
    BackHandler(onBack = onDismiss)
    val entryFocusRequester = remember { FocusRequester() }
    LaunchedEffect(related.isEmpty(), relatedLoading) { entryFocusRequester.requestFocusReliably(retries = 10) }
    Box(modifier = modifier.fillMaxSize().background(SlugYardPalette.Canvas.copy(alpha = 0.55f))) {
        Column(
            modifier = Modifier
                .align(Alignment.CenterEnd)
                .padding(SlugYardTvMetrics.PanelInset)
                .fillMaxHeight()
                .width(580.dp)
                .glassPanel(RoundedCornerShape(SlugYardTvMetrics.SheetCornerRadius))
                // The title page behind stays composed; the D-pad must not wander into it.
                .focusProperties { onExit = { cancelFocusChange() } }
                .focusGroup()
                .padding(start = 24.dp, top = 30.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                "More like this",
                modifier = Modifier.padding(start = 6.dp, end = 24.dp),
                style = MaterialTheme.typography.headlineMedium,
                color = SlugYardPalette.OnCanvas,
                maxLines = 1,
            )
            if (related.isEmpty()) {
                Text(
                    if (relatedLoading) "Looking for similar titles" else "No recommendations for this one yet.",
                    modifier = Modifier.padding(start = 6.dp),
                    style = MaterialTheme.typography.bodyLarge,
                    color = SlugYardPalette.OnCanvasMuted,
                )
                TvButton("Close", onDismiss, focusRequester = entryFocusRequester)
            } else {
                LazyVerticalGrid(
                    columns = GridCells.Fixed(RelatedColumns),
                    contentPadding = PaddingValues(start = 6.dp, end = 24.dp, top = 12.dp, bottom = 32.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    itemsIndexed(related, key = { _, poster -> poster.id }) { index, poster ->
                        PosterCard(
                            poster = HomePoster(
                                id = poster.id,
                                title = poster.title,
                                imageUrl = poster.imageUrl,
                                contentType = poster.contentType,
                                addonId = poster.addonId,
                            ),
                            onClick = { onRelatedSelected(poster) },
                            expandOnFocus = false,
                            useSpatialVerticalFocus = true,
                            focusRequester = entryFocusRequester.takeIf { index == 0 },
                            lockFocusRight = index % RelatedColumns == RelatedColumns - 1,
                        )
                    }
                }
            }
        }
    }
}
