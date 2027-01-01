package com.sluggyard.tv.ui.design

import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.dp

/** Quick to leave, soft to arrive. For frames that change size. */
val TvEaseOut = CubicBezierEasing(0.2f, 0f, 0f, 1f)

/**
 * Focused artwork rises toward the viewer: it grows a little and casts a shadow. Only the finished
 * layer is scaled, so nothing is measured or redrawn while it moves, even on a slow box.
 */
@Composable
fun Modifier.tvLift(focused: Boolean, shape: Shape, scale: Float = 1.08f): Modifier {
    val lift by animateFloatAsState(
        if (focused) 1f else 0f,
        spring(dampingRatio = 0.78f, stiffness = 480f),
        label = "lift",
    )
    return this
        .graphicsLayer {
            val grown = 1f + (scale - 1f) * lift
            scaleX = grown
            scaleY = grown
            shadowElevation = 20.dp.toPx() * lift.coerceIn(0f, 1f)
            this.shape = shape
            clip = true
        }
        .then(if (focused) Modifier.border(1.5.dp, FocusEdge, shape) else Modifier)
}

/** Light catching the rim of a raised card. */
private val FocusEdge = Brush.verticalGradient(listOf(Color(0xE6FFFFFF), Color(0x80FFFFFF)))

private val PanelFill = Brush.verticalGradient(listOf(Color(0xFA2A2C34), Color(0xFA191A20)))
private val PanelEdge = Brush.verticalGradient(listOf(Color(0x3DFFFFFF), Color(0x12FFFFFF)))

/**
 * Smoked-glass surface for anything that floats over the picture: the menu, sheets, dialogs.
 * The look is painted, not a live blur, which would cost frames on a TV box.
 */
fun Modifier.glassPanel(shape: Shape): Modifier =
    clip(shape).background(PanelFill).border(1.dp, PanelEdge, shape)
