package com.sluggyard.tv.ui.app.player

import androidx.compose.foundation.background
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import coil3.size.Size
import com.sluggyard.tv.ui.design.SlugYardPalette
import com.sluggyard.tv.ui.design.SlugYardTvMetrics
import com.sluggyard.tv.ui.app.TitleLogo
import com.sluggyard.tv.ui.app.TvButton
import com.sluggyard.tv.ui.app.preferTvBackdropUrl
import com.sluggyard.tv.ui.app.titleLogoUrl

/**
 * Single play-handoff chrome: full-bleed title art + status line.
 * Used for both auto-pick ("Finding a playable stream…") and retained-player prepare
 * ("Building player…") so those phases read as one continuous window.
 */
@Composable
fun PlayPreparingSurface(
    artUrl: String?,
    title: String,
    statusMessage: String,
    modifier: Modifier = Modifier,
    /** Stable content id so Coil never shares prepare bitmaps with Home/Details tiles. */
    contentId: String? = null,
    showProgressSpinner: Boolean = true,
    loadingProgress: Float? = null,
    availability: List<String> = emptyList(),
    showChooser: Boolean = false,
    onChooseSource: (() -> Unit)? = null,
    onBack: (() -> Unit)? = null,
    backFocusRequester: FocusRequester? = null,
    chooseSourceFocusRequester: FocusRequester? = null,
) {
    val context = LocalContext.current
    Box(modifier = modifier.fillMaxSize().background(Color.Black)) {
        val landscapeArt = artUrl?.takeIf { it.isNotBlank() }?.let { preferTvBackdropUrl(it) }
        if (!landscapeArt.isNullOrBlank()) {
            // Root cause of prepare→Home poster bleed: Coil reused full-bleed prepare decodes
            // under URL-only keys that catalog tiles also hit (Precision.EXACT still shares by
            // memoryCacheKey). Namespace by role + content id, and remount when art changes so
            // Lazy/Nav reuse cannot keep the previous painter.
            val cacheKey = "play-prepare:${contentId.orEmpty()}:$landscapeArt"
            key(cacheKey) {
                val request = remember(cacheKey) {
                    ImageRequest.Builder(context)
                        .data(landscapeArt)
                        .size(Size(1280, 720))
                        .memoryCacheKey(cacheKey)
                        .diskCacheKey(cacheKey)
                        .build()
                }
                AsyncImage(
                    model = request,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
            }
        }
        Box(Modifier.fillMaxSize().background(PreparingSideScrim).background(PreparingBottomScrim))
        Column(
            modifier = Modifier
                .align(Alignment.BottomStart)
                .padding(start = SlugYardTvMetrics.ScreenHorizontalInset, bottom = 52.dp)
                .widthIn(max = 560.dp),
        ) {
            TitleLogo(
                logoUrl = titleLogoUrl(contentId),
                title = title,
                modifier = Modifier.width(320.dp).height(92.dp),
            )
            Spacer(Modifier.height(18.dp))
            Text(
                statusMessage,
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.SemiBold,
                color = Color.White,
            )
            if (showChooser && availability.isNotEmpty()) {
                Spacer(Modifier.height(6.dp))
                Text(
                    "Also on ${availability.joinToString(", ")}",
                    style = MaterialTheme.typography.bodyLarge,
                    color = SlugYardPalette.OnCanvasMuted,
                )
            }
            if (showProgressSpinner && !showChooser) {
                Spacer(Modifier.height(18.dp))
                val bar = Modifier.width(360.dp).height(4.dp).clip(RoundedCornerShape(2.dp))
                if (loadingProgress != null) {
                    LinearProgressIndicator(
                        progress = { loadingProgress.coerceIn(0f, 1f) },
                        modifier = bar,
                        color = SlugYardPalette.Accent,
                        trackColor = Color.White.copy(alpha = 0.2f),
                        drawStopIndicator = {},
                    )
                } else {
                    LinearProgressIndicator(
                        modifier = bar,
                        color = SlugYardPalette.Accent,
                        trackColor = Color.White.copy(alpha = 0.2f),
                    )
                }
            }
            if (onBack != null || (showChooser && onChooseSource != null)) {
                Spacer(Modifier.height(20.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    if (showChooser && onChooseSource != null) {
                        TvButton("See all versions", onChooseSource, focusRequester = chooseSourceFocusRequester)
                    }
                    if (onBack != null) {
                        TvButton(if (showChooser) "Back" else "Cancel", onBack, focusRequester = backFocusRequester)
                    }
                }
            }
        }
    }
}

private val PreparingSideScrim = Brush.horizontalGradient(
    0f to SlugYardPalette.Canvas.copy(alpha = 0.9f),
    0.7f to Color.Transparent,
)
private val PreparingBottomScrim = Brush.verticalGradient(
    0.25f to Color.Transparent,
    1f to SlugYardPalette.Canvas,
)

/**
 * Prepare / Finding art. Prefer landscape backdrop; fall back to poster so the chrome is
 * never blank when meta only shipped a poster. Cross-title bleed is prevented by namespaced
 * Coil keys + contentId remount in [PlayPreparingSurface] — not by blanking the art.
 */
fun playPreparingArtUrl(backdropUrl: String?, posterUrl: String?): String? {
    backdropUrl?.takeIf { it.isNotBlank() }?.let { return it }
    return posterUrl?.takeIf { it.isNotBlank() }
}
