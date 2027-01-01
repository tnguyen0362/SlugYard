@file:OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)

package com.sluggyard.tv.ui.screens.player

import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.zIndex
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import com.sluggyard.tv.R
import com.sluggyard.tv.ui.theme.SlugYardTheme

/**
 * Bottom-banner prompt shown when sustained mid-playback starvation is detected.
 * Deliberately not a full-screen scrim: playback continues underneath — the viewer
 * can ignore it and the banner hides itself once playback has been smooth for a while.
 */
@Composable
fun StarvationFallbackOverlay(
    onAccept: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val acceptFocusRequester = remember { FocusRequester() }
    val dismissFocusRequester = remember { FocusRequester() }
    val focusManager = LocalFocusManager.current

    LaunchedEffect(Unit) {
        focusManager.clearFocus(force = true)
        repeat(3) { withFrameNanos { } }
        runCatching { acceptFocusRequester.requestFocus() }
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    0f to Color.Transparent,
                    0.55f to Color.Transparent,
                    1f to Color.Black.copy(alpha = 0.88f)
                )
            )
            .zIndex(3f),
        contentAlignment = Alignment.BottomStart
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .focusGroup()
                .padding(
                    horizontal = SlugYardTheme.spacing.xxl,
                    vertical = SlugYardTheme.spacing.md
                ),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(SlugYardTheme.spacing.lg)
        ) {
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(SlugYardTheme.spacing.xxs)
            ) {
                Text(
                    text = stringResource(R.string.player_starvation_fallback_title),
                    style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.SemiBold),
                    color = Color.White,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = stringResource(R.string.player_starvation_fallback_body),
                    style = MaterialTheme.typography.bodyMedium,
                    color = Color.White.copy(alpha = 0.72f),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }

            Row(
                horizontalArrangement = Arrangement.spacedBy(SlugYardTheme.spacing.md),
                verticalAlignment = Alignment.CenterVertically
            ) {
                DialogButton(
                    text = stringResource(R.string.player_starvation_fallback_accept),
                    onClick = onAccept,
                    isPrimary = true,
                    modifier = Modifier
                        .focusRequester(acceptFocusRequester)
                        .focusProperties { right = dismissFocusRequester }
                )

                DialogButton(
                    text = stringResource(R.string.player_starvation_fallback_dismiss),
                    onClick = onDismiss,
                    isPrimary = false,
                    modifier = Modifier
                        .focusRequester(dismissFocusRequester)
                        .focusProperties { left = acceptFocusRequester }
                )
            }
        }
    }
}
