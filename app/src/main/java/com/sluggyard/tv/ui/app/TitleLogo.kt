package com.sluggyard.tv.ui.app

import androidx.compose.foundation.layout.Box
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import coil3.request.allowHardware
import coil3.toBitmap

/** Artwork logo for an IMDb title; null when the id is not an IMDb id. */
fun titleLogoUrl(contentId: String?): String? =
    contentId?.trim()?.substringBefore(':')
        ?.takeIf { it.startsWith("tt") && it.length > 2 }
        ?.let { "https://images.metahub.space/logo/medium/$it/img" }

/** Landscape artwork for an IMDb title; null when the id is not an IMDb id. */
fun titleBackdropUrl(contentId: String?): String? =
    titleLogoUrl(contentId)?.replace("/logo/", "/background/")

/**
 * The title's own logo, falling back to its name. Studio logos are often drawn in black for light
 * posters; those are recolored white because every screen here is dark.
 *
 * Give [modifier] a fixed height so the text below does not move when the logo arrives.
 */
@Composable
fun TitleLogo(
    logoUrl: String?,
    title: String,
    modifier: Modifier = Modifier,
    textStyle: TextStyle = MaterialTheme.typography.displayMedium,
) {
    val context = LocalContext.current
    var failed by remember(logoUrl) { mutableStateOf(logoUrl.isNullOrBlank()) }
    var tintWhite by remember(logoUrl) { mutableStateOf(false) }
    Box(modifier = modifier, contentAlignment = Alignment.BottomStart) {
        if (failed) {
            Text(
                text = title,
                style = textStyle,
                fontWeight = FontWeight.Bold,
                color = Color.White,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        } else {
            AsyncImage(
                model = remember(logoUrl) {
                    ImageRequest.Builder(context)
                        .data(logoUrl)
                        .size(640, 240)
                        // Pixels are sampled below; hardware bitmaps cannot be read.
                        .allowHardware(false)
                        .build()
                },
                contentDescription = title,
                contentScale = ContentScale.Fit,
                alignment = Alignment.BottomStart,
                colorFilter = if (tintWhite) ColorFilter.tint(Color.White) else null,
                onSuccess = { tintWhite = isDarkLogo(it.result.image.toBitmap()) },
                onError = { failed = true },
                modifier = Modifier.matchParentSize(),
            )
        }
    }
}

private fun isDarkLogo(bitmap: android.graphics.Bitmap): Boolean {
    var visible = 0
    var luminance = 0f
    val stepX = (bitmap.width / 24).coerceAtLeast(1)
    val stepY = (bitmap.height / 16).coerceAtLeast(1)
    for (y in 0 until bitmap.height step stepY) {
        for (x in 0 until bitmap.width step stepX) {
            val pixel = bitmap.getPixel(x, y)
            if (android.graphics.Color.alpha(pixel) < 128) continue
            visible++
            luminance += (
                0.299f * android.graphics.Color.red(pixel) +
                    0.587f * android.graphics.Color.green(pixel) +
                    0.114f * android.graphics.Color.blue(pixel)
                ) / 255f
        }
    }
    return visible > 0 && luminance / visible < 0.22f
}
