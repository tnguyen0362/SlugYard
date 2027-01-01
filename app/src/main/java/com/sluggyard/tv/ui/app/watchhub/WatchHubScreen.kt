package com.sluggyard.tv.ui.app.watchhub

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import coil3.size.Size
import com.sluggyard.tv.ui.design.SlugYardPalette
import com.sluggyard.tv.ui.design.SlugYardTvMetrics
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import com.sluggyard.tv.ui.app.TitleLogo
import com.sluggyard.tv.ui.app.TvButton
import com.sluggyard.tv.ui.app.preferTvBackdropUrl
import com.sluggyard.tv.ui.app.titleLogoUrl
import com.sluggyard.tv.ui.app.requestFocusReliably

/**
 * Dedicated Stremio-like WatchHub surface: shows where a title is available to stream
 * on platforms/services. Informational only — Back returns to Details.
 */
@Composable
fun WatchHubScreen(
    title: String,
    posterUrl: String?,
    platforms: List<WatchHubPlatform>,
    loading: Boolean,
    @Suppress("UNUSED_PARAMETER") message: String? = null,
    onBack: () -> Unit,
    onConnectService: () -> Unit,
    contentId: String? = null,
    contentFocusRequester: FocusRequester? = null,
    modifier: Modifier = Modifier,
) {
    val backFocusRequester = contentFocusRequester ?: remember { FocusRequester() }
    val context = LocalContext.current
    BackHandler(onBack = onBack)
    LaunchedEffect(loading, platforms.size, message) {
        backFocusRequester.requestFocusReliably()
    }

    Box(modifier = modifier.fillMaxSize().background(Color.Black)) {
        if (!posterUrl.isNullOrBlank()) {
            AsyncImage(
                model = ImageRequest.Builder(context)
                    .data(preferTvBackdropUrl(posterUrl))
                    .size(Size(1280, 720))
                    .build(),
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize().background(SlugYardPalette.SurfaceElevated),
            )
        }
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        listOf(Color.Black.copy(alpha = 0.45f), Color.Black.copy(alpha = 0.92f)),
                    ),
                ),
        )
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(
                    horizontal = SlugYardTvMetrics.ScreenHorizontalInset,
                    vertical = SlugYardTvMetrics.ScreenVerticalInset,
                ),
            verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.Bottom),
        ) {
            TitleLogo(
                logoUrl = titleLogoUrl(contentId),
                title = title,
                modifier = Modifier.width(320.dp).height(92.dp),
            )
            Text(
                "Connect a streaming service to play this here",
                style = MaterialTheme.typography.headlineSmall,
                color = Color.White,
                fontWeight = FontWeight.SemiBold,
            )
            if (platforms.isNotEmpty()) {
                Text("It is also on:", style = MaterialTheme.typography.bodyLarge, color = SlugYardPalette.OnCanvasMuted)
            }
            when {
                loading -> {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(22.dp),
                            strokeWidth = 2.dp,
                            color = Color.White,
                        )
                        Text(
                            "Checking where else it is available",
                            style = MaterialTheme.typography.bodyLarge,
                            color = Color.White.copy(alpha = 0.9f),
                        )
                    }
                }
                platforms.isNotEmpty() -> {
                    LazyVerticalGrid(
                        columns = GridCells.Fixed(3),
                        contentPadding = PaddingValues(vertical = 4.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                        modifier = Modifier
                            .weight(1f, fill = false)
                            .fillMaxWidth(),
                    ) {
                        itemsIndexed(platforms, key = { _, platform -> platform.label }) { _, platform ->
                            WatchHubPlatformCard(platform)
                        }
                    }
                }
                else -> Text(
                    "TorBox, Real-Debrid or Premiumize. It takes a minute and you only do it once.",
                    style = MaterialTheme.typography.bodyLarge,
                    color = Color.White.copy(alpha = 0.88f),
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                TvButton("Connect a service", onConnectService, focusRequester = backFocusRequester)
                TvButton("Back", onBack)
            }
        }
    }
}

@Composable
private fun WatchHubPlatformCard(platform: WatchHubPlatform) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(SlugYardPalette.SurfaceElevated.copy(alpha = 0.92f))
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Text(
            platform.label,
            style = MaterialTheme.typography.titleMedium,
            color = Color.White,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        platform.detail?.let { detail ->
            Text(
                detail,
                style = MaterialTheme.typography.bodySmall,
                color = SlugYardPalette.OnCanvasMuted,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}
