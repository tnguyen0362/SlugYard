package com.sluggyard.tv.ui.app.player

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import com.sluggyard.tv.ui.app.ButtonStyle
import com.sluggyard.tv.ui.app.TvButton
import com.sluggyard.tv.ui.app.requestFocusReliably
import com.sluggyard.tv.ui.design.SlugYardPalette
import com.sluggyard.tv.ui.design.glassPanel
import com.sluggyard.tv.ui.design.SlugYardTvMetrics
import com.sluggyard.tv.ui.screens.player.PlayerPostPlayActions
import com.sluggyard.tv.ui.screens.player.PlayerUiState
import com.sluggyard.tv.ui.screens.player.PostPlayMode

/**
 * The next-episode strip: one slim row in the corner, so the last scene and the credits stay
 * visible. The button fills as the countdown runs, OK plays now, and Back keeps the credits.
 * Owns the D-pad while it is up.
 */
@Composable
fun PlayerPostPlayOverlay(
    state: PlayerUiState,
    actions: PlayerPostPlayActions,
    modifier: Modifier = Modifier,
) {
    val mode = state.postPlayMode
    AnimatedVisibility(
        visible = mode != null,
        enter = fadeIn() + slideInVertically { it / 16 },
        exit = fadeOut(),
    ) {
        val activeMode = mode ?: return@AnimatedVisibility
        val episode = activeMode.nextEpisode
        val isStillWatching = activeMode is PostPlayMode.StillWatching
        val playEnabled = isStillWatching || episode.hasAired
        NextEpisodeStrip(
            title = if (isStillWatching) "Are you still watching?" else episode.title,
            subtitle = if (playEnabled) {
                "S${episode.season} E${episode.episode}"
            } else {
                postPlayStatus(activeMode) ?: "Not out yet"
            },
            thumbnailUrl = episode.thumbnail.takeUnless { isStillWatching },
            playLabel = when {
                !playEnabled -> null
                isStillWatching -> "Keep watching"
                (activeMode as? PostPlayMode.AutoPlay)?.searching == true -> "Getting ready"
                else -> "Next episode"
            },
            secondsLeft = when (activeMode) {
                is PostPlayMode.AutoPlay -> activeMode.countdownSec
                is PostPlayMode.StillWatching -> activeMode.countdownSec
            },
            onPlay = { if (isStillWatching) actions.onContinueStillWatching() else actions.onPlayNext() },
            dismissLabel = when {
                isStillWatching -> "Stop"
                playEnabled -> "Credits"
                else -> "OK"
            },
            onDismiss = actions.onDismiss,
            bottomInset = if (state.showControls) 122.dp else 24.dp,
            focusKey = episode.videoId to isStillWatching,
            modifier = modifier,
        )
    }
}

/** Shared by the credits prompt and the end-of-file prompt, so both read as the same thing. */
@Composable
fun NextEpisodeStrip(
    title: String,
    subtitle: String,
    thumbnailUrl: String?,
    /** Null when there is nothing to play yet; only the dismiss button is shown. */
    playLabel: String?,
    secondsLeft: Int?,
    onPlay: () -> Unit,
    dismissLabel: String,
    onDismiss: () -> Unit,
    bottomInset: Dp,
    focusKey: Any,
    modifier: Modifier = Modifier,
) {
    val primaryFocusRequester = remember { FocusRequester() }
    val dismissFocusRequester = remember { FocusRequester() }
    // Seed once when the strip appears; never reclaim when the controls toggle.
    LaunchedEffect(focusKey) {
        (if (playLabel != null) primaryFocusRequester else dismissFocusRequester).requestFocusReliably(retries = 10)
    }
    Box(modifier = modifier.fillMaxSize()) {
        Row(
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(end = SlugYardTvMetrics.ScreenHorizontalInset, bottom = bottomInset)
                .glassPanel(RoundedCornerShape(SlugYardTvMetrics.SheetCornerRadius))
                .padding(8.dp)
                .focusProperties {
                    up = FocusRequester.Cancel
                    down = FocusRequester.Cancel
                }
                .focusGroup(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            thumbnailUrl?.takeIf { it.isNotBlank() }?.let { thumbnail ->
                AsyncImage(
                    model = thumbnail,
                    contentDescription = null,
                    modifier = Modifier
                        .size(86.dp, 48.dp)
                        .clip(RoundedCornerShape(18.dp))
                        .background(SlugYardPalette.SurfaceElevated),
                    contentScale = ContentScale.Crop,
                )
            }
            Column(modifier = Modifier.padding(horizontal = 12.dp).widthIn(max = 180.dp)) {
                Text(
                    title,
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                    color = SlugYardPalette.OnCanvas,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    subtitle,
                    style = MaterialTheme.typography.labelMedium,
                    color = SlugYardPalette.OnCanvasMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (playLabel != null) {
                CountdownButton(playLabel, secondsLeft, onPlay, primaryFocusRequester)
                Spacer(Modifier.width(4.dp))
            }
            TvButton(
                label = dismissLabel,
                onClick = onDismiss,
                style = ButtonStyle.Ghost,
                focusRequester = dismissFocusRequester,
                modifier = Modifier.focusProperties { right = FocusRequester.Cancel },
            )
        }
    }
}

/** Fills from the left over the countdown, so the time left is visible without reading a number. */
@Composable
private fun CountdownButton(
    label: String,
    secondsLeft: Int?,
    onClick: () -> Unit,
    focusRequester: FocusRequester,
) {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    var total by remember { mutableIntStateOf(0) }
    if (secondsLeft != null && secondsLeft > total) total = secondsLeft
    val progress by animateFloatAsState(
        if (secondsLeft == null || total == 0) 0f else 1f - (secondsLeft - 1).coerceAtLeast(0) / total.toFloat(),
        tween(1_000, easing = LinearEasing),
        label = "countdown",
    )
    val resting = if (focused) Color(0xFFBDBCB8) else SlugYardPalette.Control
    val filled = if (focused) SlugYardPalette.FocusRing else SlugYardPalette.OnCanvasMuted.copy(alpha = 0.5f)
    val content = if (focused) SlugYardPalette.OnFocus else SlugYardPalette.OnCanvas
    Row(
        modifier = Modifier
            .focusRequester(focusRequester)
            .focusProperties { left = FocusRequester.Cancel }
            .height(44.dp)
            .clip(RoundedCornerShape(SlugYardTvMetrics.ButtonCornerRadius))
            .drawBehind {
                drawRect(if (secondsLeft == null) filled.takeIf { focused } ?: resting else resting)
                if (secondsLeft != null) drawRect(filled, size = size.copy(width = size.width * progress))
            }
            .clickable(interactionSource = interaction, indication = null, onClick = onClick)
            .semantics {
                contentDescription = if (secondsLeft != null) "$label, in $secondsLeft seconds" else label
                role = Role.Button
            }
            .padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Icon(Icons.Filled.PlayArrow, contentDescription = null, tint = content, modifier = Modifier.size(20.dp))
        Text(
            label,
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold,
            color = content,
            maxLines = 1,
        )
    }
}

private fun postPlayStatus(mode: PostPlayMode): String? = when (mode) {
    is PostPlayMode.AutoPlay -> when {
        !mode.nextEpisode.hasAired -> mode.nextEpisode.unairedMessage ?: "Not yet available"
        mode.searching -> "Getting it ready"
        mode.countdownSec != null -> "Starts in ${mode.countdownSec} seconds"
        else -> null
    }
    is PostPlayMode.StillWatching -> mode.countdownSec?.let { "Stops in ${it} seconds" }
}
