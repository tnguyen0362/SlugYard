package com.sluggyard.tv.ui.app

import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.sluggyard.tv.ui.design.SlugYardPalette
import com.sluggyard.tv.ui.design.TvEaseOut
import com.sluggyard.tv.ui.design.glassPanel
import com.sluggyard.tv.ui.design.SlugYardTvMetrics

class NavRailItem(
    val label: String,
    val icon: ImageVector,
    val selected: Boolean,
    /** Sits at the bottom, away from the browsing destinations. */
    val pinnedToBottom: Boolean = false,
    val onClick: () -> Unit,
)

/**
 * The app's only menu. It rests as icons, opens with labels while it holds focus, and always
 * receives focus on the current screen's entry. Left or Back reaches it from any root screen.
 */
@Composable
fun NavRail(
    items: List<NavRailItem>,
    profileInitial: String,
    onProfileClick: () -> Unit,
    expanded: Boolean,
    focusRequester: FocusRequester,
    onFocusedChanged: (Boolean) -> Unit,
    /** Moves focus into the screen; returns false when nothing there can take it. */
    onExitRight: () -> Boolean,
    modifier: Modifier = Modifier,
) {
    val width by animateDpAsState(
        if (expanded) SlugYardTvMetrics.RailExpandedWidth else SlugYardTvMetrics.RailWidth,
        tween(220, easing = TvEaseOut),
        label = "rail width",
    )
    Column(
        modifier = modifier
            .fillMaxHeight()
            .width(width)
            .onFocusChanged { onFocusedChanged(it.hasFocus) }
            .onPreviewKeyEvent { event ->
                event.type == KeyEventType.KeyDown && event.key == Key.DirectionRight && onExitRight()
            }
            .focusProperties { onEnter = { focusRequester.requestFocus() } }
            .focusGroup()
            .then(
                if (expanded) {
                    Modifier
                        .padding(start = 10.dp, top = 10.dp, bottom = 10.dp)
                        .glassPanel(RoundedCornerShape(SlugYardTvMetrics.SheetCornerRadius))
                        .padding(vertical = 14.dp)
                } else {
                    Modifier.padding(vertical = 24.dp)
                },
            ),
    ) {
        RailRow(
            label = "Switch profile",
            expanded = expanded,
            selected = false,
            onClick = onProfileClick,
            leading = {
                Box(
                    modifier = Modifier.size(28.dp).clip(CircleShape).background(SlugYardPalette.Accent),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        profileInitial,
                        color = SlugYardPalette.OnAccent,
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.Bold,
                    )
                }
            },
        )
        Spacer(Modifier.height(18.dp))
        items.filterNot(NavRailItem::pinnedToBottom).forEach { RailItemRow(it, expanded, focusRequester) }
        Spacer(Modifier.weight(1f))
        items.filter(NavRailItem::pinnedToBottom).forEach { RailItemRow(it, expanded, focusRequester) }
    }
}

@Composable
private fun RailItemRow(item: NavRailItem, expanded: Boolean, selectedFocusRequester: FocusRequester) {
    RailRow(
        label = item.label,
        expanded = expanded,
        selected = item.selected,
        onClick = item.onClick,
        modifier = if (item.selected) Modifier.focusRequester(selectedFocusRequester) else Modifier,
        leading = { tint ->
            Icon(item.icon, contentDescription = null, tint = tint, modifier = Modifier.size(24.dp))
        },
    )
}

@Composable
private fun RailRow(
    label: String,
    expanded: Boolean,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    leading: @Composable (Color) -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val content = when {
        focused -> SlugYardPalette.OnFocus
        selected -> SlugYardPalette.OnCanvas
        else -> SlugYardPalette.OnCanvasMuted
    }
    Box(modifier = Modifier.fillMaxWidth().height(48.dp), contentAlignment = Alignment.CenterStart) {
        Row(
            modifier = modifier
                .padding(horizontal = 10.dp)
                .fillMaxWidth()
                .height(44.dp)
                .clip(RoundedCornerShape(SlugYardTvMetrics.ButtonCornerRadius))
                .background(
                    when {
                        focused -> SlugYardPalette.FocusRing
                        selected -> SlugYardPalette.Control
                        else -> Color.Transparent
                    },
                )
                .clickable(interactionSource = interaction, indication = null, onClick = onClick)
                .semantics {
                    contentDescription = label
                    role = Role.Button
                    this.selected = selected
                },
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(Modifier.width(44.dp), contentAlignment = Alignment.Center) { leading(content) }
            if (expanded) {
                Text(
                    label,
                    modifier = Modifier.offset(x = 6.dp),
                    color = content,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    softWrap = false,
                )
            }
        }
    }
}
