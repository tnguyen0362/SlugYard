package com.sluggyard.tv.ui.design

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.Typography
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.sluggyard.tv.R

/**
 * TV-first visual primitives.
 *
 * One rule carries the whole interface: **warm white is where you are, gold is progress and
 * brand.** Focus is always a white fill (buttons, rows) or a raised card (artwork), so the viewer
 * never has to work out which of two highlights is the cursor. Artwork supplies the color.
 */
object SlugYardPalette {
    val Canvas = Color(0xFF08090B)
    val Surface = Color(0xFF14161B)
    val SurfaceElevated = Color(0xFF23262E)
    val OnCanvas = Color(0xFFF4F3EF)
    val OnCanvasMuted = Color(0xFFAEB0B8)
    val Accent = Color(0xFFF2C94C)
    val OnAccent = Color(0xFF191405)
    /** Fill of the focused button or row, and the ring around focused artwork. */
    val FocusRing = Color(0xFFF4F3EF)
    val OnFocus = Color(0xFF111111)
    val OnFocusMuted = Color(0xFF4B4B50)
    /** Resting fill for buttons that sit on artwork. */
    val Control = Color(0x24FFFFFF)
    /** Destructive / hard error only — never primary brand fill. */
    val Danger = Color(0xFFFF6B6B)
    val Divider = Color(0xFF2A2D35)
}

object SlugYardTvMetrics {
    val ScreenHorizontalInset = 48.dp
    val ScreenVerticalInset = 32.dp
    val CardCornerRadius = 12.dp
    val ButtonCornerRadius = 22.dp
    val PillCornerRadius = 50.dp
    val FocusRingWidth = 3.dp
    val RowGap = 16.dp
    val SettingsRowRadius = 14.dp
    val SheetCornerRadius = 26.dp
    /** Gap between a floating panel and the edge of the screen. */
    val PanelInset = 14.dp
    val ShelfTitleGap = 12.dp

    /** Floating menu across the top of every main screen; content starts at [TopBarContentTop]. */
    val TopBarInset = 16.dp
    val TopBarHeight = 44.dp
    val TopBarContentTop = 84.dp

    /** Fixed title area above the Home shelves. */
    val HomeSpotlightHeight = 252.dp
    val PosterWidth = 116.dp
    val PosterHeight = 174.dp
    val ContinueCardWidth = 192.dp
    val ContinueCardHeight = 108.dp
}

/**
 * Hanken Grotesk (SIL OFL). The weight axis must be set per face: without variationSettings every
 * weight renders at the font's default, which is why the old type looked thin from the couch.
 */
@OptIn(ExperimentalTextApi::class)
private fun hanken(weight: FontWeight) = Font(
    resId = R.font.hanken_grotesk_variable,
    weight = weight,
    variationSettings = FontVariation.Settings(FontVariation.weight(weight.weight)),
)

val SlugYardFontFamily = FontFamily(
    hanken(FontWeight.Normal),
    hanken(FontWeight.Medium),
    hanken(FontWeight.SemiBold),
    hanken(FontWeight.Bold),
)

/** One family throughout; hierarchy comes from size and weight. */
private val SlugYardTypography = Typography(
    // LargeTitle / hero titles
    displayLarge = androidx.compose.ui.text.TextStyle(
        fontFamily = SlugYardFontFamily,
        fontWeight = FontWeight.Bold,
        fontSize = 38.sp,
        lineHeight = 42.sp,
        letterSpacing = (-0.4).sp,
        lineHeightStyle = LineHeightStyle.Default,
    ),
    displayMedium = androidx.compose.ui.text.TextStyle(
        fontFamily = SlugYardFontFamily,
        fontWeight = FontWeight.Bold,
        fontSize = 34.sp,
        lineHeight = 38.sp,
        letterSpacing = (-0.4).sp,
    ),
    displaySmall = androidx.compose.ui.text.TextStyle(
        fontFamily = SlugYardFontFamily,
        fontWeight = FontWeight.Bold,
        fontSize = 30.sp,
        lineHeight = 34.sp,
        letterSpacing = (-0.4).sp,
    ),
    // Title1–Title2
    headlineLarge = androidx.compose.ui.text.TextStyle(
        fontFamily = SlugYardFontFamily,
        fontWeight = FontWeight.SemiBold,
        fontSize = 30.sp,
        lineHeight = 36.sp,
        letterSpacing = (-0.25).sp,
    ),
    headlineMedium = androidx.compose.ui.text.TextStyle(
        fontFamily = SlugYardFontFamily,
        fontWeight = FontWeight.SemiBold,
        fontSize = 24.sp,
        lineHeight = 30.sp,
        letterSpacing = (-0.2).sp,
    ),
    headlineSmall = androidx.compose.ui.text.TextStyle(
        fontFamily = SlugYardFontFamily,
        fontWeight = FontWeight.Medium,
        fontSize = 21.sp,
        lineHeight = 26.sp,
        letterSpacing = (-0.1).sp,
    ),
    // Title3–Title4 / Headline
    titleLarge = androidx.compose.ui.text.TextStyle(
        fontFamily = SlugYardFontFamily,
        fontWeight = FontWeight.Medium,
        fontSize = 20.sp,
        lineHeight = 26.sp,
        letterSpacing = (-0.1).sp,
    ),
    titleMedium = androidx.compose.ui.text.TextStyle(
        fontFamily = SlugYardFontFamily,
        fontWeight = FontWeight.Medium,
        fontSize = 18.sp,
        lineHeight = 24.sp,
    ),
    titleSmall = androidx.compose.ui.text.TextStyle(
        fontFamily = SlugYardFontFamily,
        fontWeight = FontWeight.Medium,
        fontSize = 16.sp,
        lineHeight = 22.sp,
    ),
    // Body / SmallBody
    bodyLarge = androidx.compose.ui.text.TextStyle(
        fontFamily = SlugYardFontFamily,
        fontWeight = FontWeight.Normal,
        fontSize = 16.sp,
        lineHeight = 24.sp,
    ),
    bodyMedium = androidx.compose.ui.text.TextStyle(
        fontFamily = SlugYardFontFamily,
        fontWeight = FontWeight.Normal,
        fontSize = 14.sp,
        lineHeight = 20.sp,
        letterSpacing = (-0.15).sp,
    ),
    bodySmall = androidx.compose.ui.text.TextStyle(
        fontFamily = SlugYardFontFamily,
        fontWeight = FontWeight.Normal,
        fontSize = 13.sp,
        lineHeight = 18.sp,
        letterSpacing = 0.15.sp,
    ),
    // Caption / labels
    labelLarge = androidx.compose.ui.text.TextStyle(
        fontFamily = SlugYardFontFamily,
        fontWeight = FontWeight.Medium,
        fontSize = 14.sp,
        lineHeight = 18.sp,
        letterSpacing = 0.sp,
    ),
    labelMedium = androidx.compose.ui.text.TextStyle(
        fontFamily = SlugYardFontFamily,
        fontWeight = FontWeight.Medium,
        fontSize = 13.sp,
        lineHeight = 16.sp,
        letterSpacing = 0.1.sp,
    ),
    labelSmall = androidx.compose.ui.text.TextStyle(
        fontFamily = SlugYardFontFamily,
        fontWeight = FontWeight.Medium,
        fontSize = 12.sp,
        lineHeight = 14.sp,
        letterSpacing = 0.15.sp,
    ),
)

private val SlugYardColors = darkColorScheme(
    primary = SlugYardPalette.Accent,
    onPrimary = SlugYardPalette.OnAccent,
    background = SlugYardPalette.Canvas,
    onBackground = SlugYardPalette.OnCanvas,
    surface = SlugYardPalette.Surface,
    onSurface = SlugYardPalette.OnCanvas,
    surfaceVariant = SlugYardPalette.SurfaceElevated,
    onSurfaceVariant = SlugYardPalette.OnCanvasMuted,
    error = SlugYardPalette.Danger,
    outline = SlugYardPalette.Divider,
)

@Composable
fun SlugYardTvTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = SlugYardColors,
        typography = SlugYardTypography,
        shapes = androidx.compose.material3.Shapes(
            extraSmall = RoundedCornerShape(SlugYardTvMetrics.ButtonCornerRadius),
            small = RoundedCornerShape(SlugYardTvMetrics.ButtonCornerRadius),
            medium = RoundedCornerShape(SlugYardTvMetrics.SheetCornerRadius),
            large = RoundedCornerShape(SlugYardTvMetrics.SheetCornerRadius),
            extraLarge = RoundedCornerShape(12.dp),
        ),
        content = content,
    )
}
