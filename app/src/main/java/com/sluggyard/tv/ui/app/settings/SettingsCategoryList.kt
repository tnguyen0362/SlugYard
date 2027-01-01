package com.sluggyard.tv.ui.app.settings

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.sluggyard.tv.ui.app.requestFocusReliably
import com.sluggyard.tv.ui.design.SlugYardPalette
import com.sluggyard.tv.ui.design.SlugYardTvMetrics
import kotlinx.coroutines.delay

/** Sections on the left; highlighting one shows its settings on the right. */
@Composable
internal fun SettingsTwoPane(
    selected: SettingsSection,
    onSelected: (SettingsSection) -> Unit,
    entryFocusRequester: FocusRequester,
    onExitLeft: () -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable (SettingsSection) -> Unit,
) {
    var paneHasFocus by remember { mutableStateOf(false) }
    val paneFocusRequester = remember { FocusRequester() }
    var highlighted by remember { mutableStateOf(selected) }
    LaunchedEffect(Unit) { entryFocusRequester.requestFocusReliably(retries = 8) }
    LaunchedEffect(highlighted) {
        if (highlighted != selected) {
            delay(120)
            onSelected(highlighted)
        }
    }
    BackHandler(enabled = paneHasFocus) { runCatching { entryFocusRequester.requestFocus() } }

    Row(
        modifier = modifier
            .fillMaxSize()
            .background(SlugYardPalette.Canvas)
            .padding(start = SlugYardTvMetrics.RailContentStart),
    ) {
        Column(
            modifier = Modifier
                .width(252.dp)
                .padding(top = 34.dp)
                .onPreviewKeyEvent { event ->
                    if (event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                    when (event.key) {
                        Key.DirectionLeft -> { onExitLeft(); true }
                        // The pane opens at its first setting, not at whatever is level with the section.
                        Key.DirectionRight -> runCatching { paneFocusRequester.requestFocus() }.getOrDefault(false)
                        else -> false
                    }
                }
                .focusGroup(),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text("Settings", style = MaterialTheme.typography.displaySmall, color = SlugYardPalette.OnCanvas)
            Spacer(Modifier.height(16.dp))
            SettingsSection.entries.forEach { section ->
                SectionRow(
                    section = section,
                    selected = section == highlighted,
                    onFocused = { highlighted = section },
                    modifier = if (section == highlighted) Modifier.focusRequester(entryFocusRequester) else Modifier,
                )
            }
        }
        key(selected) {
            Column(
                modifier = Modifier
                    .weight(1f)
                    .onFocusChanged { paneHasFocus = it.hasFocus }
                    .focusRequester(paneFocusRequester)
                    .focusRestorer()
                    .focusGroup()
                    .verticalScroll(rememberScrollState())
                    .padding(start = 40.dp, end = 40.dp, top = 38.dp, bottom = 56.dp),
                verticalArrangement = Arrangement.spacedBy(26.dp),
            ) {
                content(selected)
            }
        }
    }
}

@Composable
private fun SectionRow(
    section: SettingsSection,
    selected: Boolean,
    onFocused: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    Column(
        modifier = modifier
            .onFocusChanged { if (it.isFocused) onFocused() }
            .fillMaxWidth()
            .clip(RoundedCornerShape(SlugYardTvMetrics.SettingsRowRadius))
            .background(
                when {
                    focused -> SlugYardPalette.FocusRing
                    selected -> SlugYardPalette.SurfaceElevated
                    else -> Color.Transparent
                },
            )
            .clickable(interactionSource = interaction, indication = null, onClick = onFocused)
            .padding(horizontal = 14.dp, vertical = 9.dp),
    ) {
        Text(
            section.title,
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold,
            color = when {
                focused -> SlugYardPalette.OnFocus
                selected -> SlugYardPalette.OnCanvas
                else -> SlugYardPalette.OnCanvasMuted
            },
        )
        Text(
            section.description,
            style = MaterialTheme.typography.labelMedium,
            color = if (focused) SlugYardPalette.OnFocusMuted else SlugYardPalette.OnCanvasMuted,
        )
    }
}
