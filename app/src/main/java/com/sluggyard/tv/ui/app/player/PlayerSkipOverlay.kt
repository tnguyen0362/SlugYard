package com.sluggyard.tv.ui.app.player

import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.unit.dp
import com.sluggyard.tv.ui.app.TvButton
import com.sluggyard.tv.ui.app.requestFocusReliably
import com.sluggyard.tv.ui.design.SlugYardTvMetrics
import com.sluggyard.tv.ui.screens.player.PlayerSkipActions
import com.sluggyard.tv.ui.screens.player.PlayerUiState

/**
 * One button, already highlighted: OK skips, Back hides it. It never appears over the credits;
 * the next-episode card owns the end of the file.
 */
@Composable
fun PlayerSkipOverlay(
    state: PlayerUiState,
    actions: PlayerSkipActions,
    focusRequester: FocusRequester,
    /** Where Down leads while the controls are open. */
    menu: FocusRequester,
    /** Lets the controls lead back here. */
    fromMenu: FocusRequester,
    modifier: Modifier = Modifier,
) {
    val interval = state.activeSkipInterval
    val visible = interval != null &&
        !state.skipIntervalDismissed &&
        !state.showPauseOverlay &&
        !state.showLoadingOverlay &&
        state.postPlayMode == null
    LaunchedEffect(visible) { actions.onVisibilityChanged(visible) }
    // Once per segment. Re-requesting whenever the controls toggle would steal OK from Play/Pause.
    // Takes the cursor only from the bare video, never from a viewer using the menu.
    LaunchedEffect(visible, interval?.startTime, interval?.type, state.showControls) {
        if (visible && !state.showControls) focusRequester.requestFocusReliably(retries = 10)
    }
    val bottom by animateDpAsState(if (state.showControls) 122.dp else 32.dp, tween(160), label = "skip position")
    AnimatedVisibility(visible = visible, enter = fadeIn(tween(180)), exit = fadeOut(tween(220))) {
        Box(modifier = modifier.fillMaxSize()) {
            TvButton(
                label = skipLabel(interval?.type.orEmpty()),
                onClick = actions.onSkip,
                icon = Icons.Filled.SkipNext,
                focusRequester = focusRequester,
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .focusRequester(fromMenu)
                    .focusProperties {
                        if (state.showControls) {
                            down = menu
                            left = menu
                        }
                    }
                    .padding(end = SlugYardTvMetrics.ScreenHorizontalInset, bottom = bottom),
            )
        }
    }
}

private fun skipLabel(type: String): String = when {
    type.contains("recap", ignoreCase = true) -> "Skip recap"
    type.equals("intro", ignoreCase = true) ||
        type.equals("op", ignoreCase = true) ||
        type.equals("mixed-op", ignoreCase = true) ||
        type.contains("opening", ignoreCase = true) -> "Skip intro"
    else -> "Skip segment"
}
