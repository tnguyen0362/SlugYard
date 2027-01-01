package com.sluggyard.tv.ui.screens.player

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import com.sluggyard.tv.ui.app.player.NextEpisodeStrip

/** Shown on the last frame when autoplay is off: nothing happens until the viewer chooses. */
@Composable
fun NextEpisodeEndPromptOverlay(
    nextEpisode: NextEpisodeInfo,
    onContinue: () -> Unit,
    onReturnToDetails: () -> Unit,
    modifier: Modifier = Modifier,
) {
    NextEpisodeStrip(
        title = nextEpisode.title,
        subtitle = if (nextEpisode.isOtherType) "Up next" else "S${nextEpisode.season} E${nextEpisode.episode}",
        thumbnailUrl = nextEpisode.thumbnail,
        playLabel = "Next episode",
        secondsLeft = null,
        onPlay = onContinue,
        dismissLabel = "Done",
        onDismiss = onReturnToDetails,
        bottomInset = 24.dp,
        focusKey = nextEpisode.videoId,
        modifier = modifier.zIndex(3f),
    )
}
