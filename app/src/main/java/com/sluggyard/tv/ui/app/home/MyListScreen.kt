package com.sluggyard.tv.ui.app.home

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.sluggyard.tv.ui.app.TvButton
import com.sluggyard.tv.ui.app.requestFocusReliably
import com.sluggyard.tv.ui.design.SlugYardPalette
import com.sluggyard.tv.ui.design.SlugYardTvMetrics

private const val Columns = 6

/** Everything the viewer saved, in one grid. */
@Composable
fun MyListScreen(
    posters: List<HomePoster>,
    onPosterSelected: (HomePoster) -> Unit,
    onPosterLongPress: (HomePoster) -> Unit,
    onBrowse: () -> Unit,
    onExitUp: () -> Unit,
    contentFocusRequester: FocusRequester,
    gridState: LazyGridState,
    focusMemory: HomeFocusMemory,
    modifier: Modifier = Modifier,
) {
    var entryIndex by remember { mutableIntStateOf(focusMemory.posterIndexByRow["my_list"] ?: 0) }
    LaunchedEffect(posters.isEmpty(), posters.size) {
        contentFocusRequester.requestFocusReliably(retries = 8)
    }
    Column(
        modifier = modifier
            .fillMaxSize()
            .background(SlugYardPalette.Canvas)
            .padding(start = SlugYardTvMetrics.ScreenHorizontalInset - 8.dp, top = SlugYardTvMetrics.TopBarContentTop),
    ) {
        Text(
            "My List",
            modifier = Modifier.padding(start = 8.dp, bottom = 10.dp),
            style = MaterialTheme.typography.displaySmall,
            color = SlugYardPalette.OnCanvas,
        )
        if (posters.isEmpty()) {
            Column(
                modifier = Modifier.padding(start = 8.dp, top = 8.dp),
                verticalArrangement = Arrangement.spacedBy(18.dp),
            ) {
                Text(
                    "Nothing saved yet. Open any movie or show and choose My list to keep it here.",
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = FontWeight.Medium,
                    color = SlugYardPalette.OnCanvasMuted,
                )
                TvButton("Browse movies and shows", onBrowse, focusRequester = contentFocusRequester)
            }
            return@Column
        }
        LazyVerticalGrid(
            columns = GridCells.Fixed(Columns),
            state = gridState,
            contentPadding = PaddingValues(start = 8.dp, end = 40.dp, top = 12.dp, bottom = 40.dp),
            horizontalArrangement = Arrangement.spacedBy(14.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            itemsIndexed(posters, key = { _, poster -> poster.id }) { index, poster ->
                PosterCard(
                    poster = poster,
                    onClick = { onPosterSelected(poster) },
                    onLongClick = { onPosterLongPress(poster) },
                    focusRequester = contentFocusRequester
                        .takeIf { index == entryIndex.coerceIn(0, posters.lastIndex) },
                    useSpatialVerticalFocus = true,
                    onFocusUp = onExitUp.takeIf { index < Columns },
                    lockFocusRight = index % Columns == Columns - 1 || index == posters.lastIndex,
                    onFocusedChanged = { focused ->
                        if (focused) {
                            entryIndex = index
                            focusMemory.posterIndexByRow["my_list"] = index
                        }
                    },
                    expandOnFocus = false,
                )
            }
        }
    }
}
