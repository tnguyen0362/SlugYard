package com.sluggyard.tv.ui.app

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import com.sluggyard.tv.ui.design.SlugYardPalette
import com.sluggyard.tv.ui.design.SlugYardTvMetrics
import kotlinx.coroutines.launch

class TopNavItem(
    val label: String,
    val selected: Boolean,
    /** Shown instead of the label. */
    val icon: ImageVector? = null,
    /** Sits in the right corner, away from the browsing destinations. */
    val inCorner: Boolean = false,
    val onClick: () -> Unit,
)

/**
 * The app's only menu: one line of glass over the artwork. One highlight slides between the
 * entries; it is faint on the current screen's entry at rest and white while the cursor is here.
 * Up or Back reaches it from any main screen, always landing on the current entry.
 */
@Composable
fun TopNav(
    items: List<TopNavItem>,
    profileInitial: String,
    onProfileClick: () -> Unit,
    /** Picture behind the bar; tints the glass. */
    artworkUrl: String?,
    focusRequester: FocusRequester,
    onFocusedChanged: (Boolean) -> Unit,
    /** Moves focus into the screen; returns false when nothing there can take it. */
    onExitDown: () -> Boolean,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier
            .fillMaxWidth()
            .padding(top = SlugYardTvMetrics.TopBarInset)
            .onFocusChanged { onFocusedChanged(it.hasFocus) }
            .onPreviewKeyEvent { event ->
                event.type == KeyEventType.KeyDown && event.key == Key.DirectionDown && onExitDown()
            }
            // Nothing is above the bar; unhandled, Compose wraps focus back into the content.
            .stopAt(Key.DirectionUp)
            .focusProperties { onEnter = { focusRequester.requestFocus() } }
            .focusGroup(),
    ) {
        val (corner, main) = items.partition(TopNavItem::inCorner)
        GlassStrip(artworkUrl, Modifier.align(Alignment.TopCenter)) {
            NavEntries(main, focusRequester)
        }
        Row(
            modifier = Modifier.align(Alignment.TopEnd).padding(end = SlugYardTvMetrics.ScreenHorizontalInset),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            corner.forEach { item ->
                CornerButton(
                    label = item.label,
                    onClick = item.onClick,
                    selected = item.selected,
                    modifier = if (item.selected) Modifier.focusRequester(focusRequester) else Modifier,
                ) { tint -> Icon(item.icon!!, contentDescription = null, tint = tint, modifier = Modifier.size(21.dp)) }
            }
            CornerButton(
                label = "Switch profile",
                onClick = onProfileClick,
                selected = true,
                modifier = Modifier.stopAt(Key.DirectionRight),
            ) { tint ->
                Text(
                    profileInitial,
                    color = tint,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                )
            }
        }
    }
}

/** Keeps the cursor here when [key] points past the edge of the bar. */
private fun Modifier.stopAt(key: Key): Modifier =
    onPreviewKeyEvent { it.type == KeyEventType.KeyDown && it.key == key }

@Composable
private fun NavEntries(items: List<TopNavItem>, selectedFocusRequester: FocusRequester) {
    val bounds = remember { mutableStateMapOf<Int, Pair<Float, Float>>() }
    var focusedIndex by remember { mutableStateOf<Int?>(null) }
    val selectedIndex = items.indexOfFirst(TopNavItem::selected).takeIf { it >= 0 }
    val target = (focusedIndex ?: selectedIndex)?.let(bounds::get)
    val left = remember { Animatable(0f) }
    val width = remember { Animatable(0f) }
    LaunchedEffect(target) {
        val (x, w) = target ?: return@LaunchedEffect
        if (width.value == 0f) {
            left.snapTo(x)
            width.snapTo(w)
        } else {
            launch { left.animateTo(x, spring(dampingRatio = 0.82f, stiffness = 620f)) }
            launch { width.animateTo(w, spring(dampingRatio = 0.9f, stiffness = 620f)) }
        }
    }
    val fill by animateColorAsState(
        if (focusedIndex != null) SlugYardPalette.FocusRing else Color(0x33FFFFFF),
        tween(140),
        label = "menu highlight",
    )
    Row(
        modifier = Modifier
            .fillMaxHeight()
            .padding(4.dp)
            .drawBehind {
                if (target != null) {
                    drawRoundRect(
                        fill,
                        topLeft = Offset(left.value, 0f),
                        size = Size(width.value, size.height),
                        cornerRadius = CornerRadius(size.height / 2),
                    )
                }
            },
    ) {
        items.forEachIndexed { index, item ->
            val focused = focusedIndex == index
            val tint by animateColorAsState(
                when {
                    focused -> SlugYardPalette.OnFocus
                    item.selected -> SlugYardPalette.OnCanvas
                    else -> Color(0xC7FFFFFF)
                },
                tween(140),
                label = "menu label",
            )
            Box(
                modifier = Modifier
                    .onGloballyPositioned { bounds[index] = it.positionInParent().x to it.size.width.toFloat() }
                    .then(if (item.selected) Modifier.focusRequester(selectedFocusRequester) else Modifier)
                    .onFocusChanged {
                        if (it.isFocused) focusedIndex = index else if (focusedIndex == index) focusedIndex = null
                    }
                    .then(if (index == 0) Modifier.stopAt(Key.DirectionLeft) else Modifier)
                    .navEntry(item.label, item.selected, item.onClick)
                    .fillMaxHeight()
                    .padding(horizontal = if (item.icon != null) 14.dp else 18.dp),
                contentAlignment = Alignment.Center,
            ) {
                if (item.icon != null) {
                    Icon(item.icon, contentDescription = null, tint = tint, modifier = Modifier.size(21.dp))
                } else {
                    Text(
                        item.label,
                        color = tint,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                    )
                }
            }
        }
    }
}

@Composable
private fun CornerButton(
    label: String,
    onClick: () -> Unit,
    selected: Boolean,
    modifier: Modifier = Modifier,
    content: @Composable (Color) -> Unit,
) {
    var focused by remember { mutableStateOf(false) }
    Box(
        modifier = modifier
            .size(SlugYardTvMetrics.TopBarHeight)
            .clip(CircleShape)
            .background(
                when {
                    focused -> SlugYardPalette.FocusRing
                    selected -> Color(0xB33A3D46)
                    else -> Color(0x8C1B1D23)
                },
            )
            .border(1.dp, GlassEdge, CircleShape)
            .onFocusChanged { focused = it.isFocused }
            .navEntry(label, selected, onClick),
        contentAlignment = Alignment.Center,
    ) { content(if (focused) SlugYardPalette.OnFocus else Color(0xE6FFFFFF)) }
}

@Composable
private fun Modifier.navEntry(label: String, selected: Boolean, onClick: () -> Unit): Modifier =
    clickable(remember { MutableInteractionSource() }, indication = null, onClick = onClick)
        .semantics {
            contentDescription = label
            role = Role.Tab
            this.selected = selected
        }

/**
 * Frosted glass without a live blur: the artwork again at a few pixels wide, stretched to the
 * screen so it lines up with the sharp picture behind. Costs one tiny texture.
 */
@Composable
private fun GlassStrip(artworkUrl: String?, modifier: Modifier, content: @Composable () -> Unit) {
    val context = LocalContext.current
    val configuration = LocalConfiguration.current
    Box(
        modifier = modifier
            .height(SlugYardTvMetrics.TopBarHeight)
            .clip(CircleShape)
            .background(Color(0xFF1B1D23))
            .border(1.dp, GlassEdge, CircleShape),
    ) {
        if (artworkUrl != null) {
            Box(Modifier.matchParentSize()) {
                AsyncImage(
                    model = remember(artworkUrl) {
                        ImageRequest.Builder(context)
                            .data(artworkUrl)
                            .size(32, 18)
                            .memoryCacheKey("glass:$artworkUrl")
                            .diskCacheKey("home-backdrop:$artworkUrl")
                            .build()
                    },
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    filterQuality = FilterQuality.High,
                    modifier = Modifier
                        // requiredSize centers on the bar; move down so its top meets the screen's.
                        .offset(
                            y = configuration.screenHeightDp.dp / 2 -
                                SlugYardTvMetrics.TopBarInset - SlugYardTvMetrics.TopBarHeight / 2,
                        )
                        .requiredSize(configuration.screenWidthDp.dp, configuration.screenHeightDp.dp),
                )
                Box(Modifier.fillMaxSize().background(GlassTint))
            }
        }
        content()
    }
}

private val GlassTint = Brush.verticalGradient(listOf(Color(0x8C24262E), Color(0xB3121318)))
private val GlassEdge = Brush.verticalGradient(listOf(Color(0x4DFFFFFF), Color(0x14FFFFFF)))
