package com.sluggyard.tv.ui.app.player

import android.view.KeyEvent as AndroidKeyEvent
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.filled.Replay
import androidx.compose.material.icons.filled.SwapHoriz
import com.sluggyard.tv.ui.app.TitleLogo
import com.sluggyard.tv.ui.app.TvButton
import com.sluggyard.tv.ui.app.titleLogoUrl
import androidx.compose.foundation.focusable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.PlaylistPlay
import androidx.compose.material.icons.filled.AspectRatio
import androidx.compose.material.icons.filled.Audiotrack
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.filled.Subtitles
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import com.sluggyard.tv.ui.design.SlugYardPalette
import com.sluggyard.tv.ui.design.SlugYardTvMetrics
import com.sluggyard.tv.ui.screens.player.PlayerNextEpisodeRules
import com.sluggyard.tv.ui.screens.player.PlayerUiState
import com.sluggyard.tv.ui.screens.player.PlayerControlActions
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.ui.unit.sp
import com.sluggyard.tv.ui.util.languageCodeToName
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.concurrent.TimeUnit

internal const val PlayAction = "play"

/** Rewrite-owned ten-foot control layer; playback and source-selection mechanics stay below it. */
@Composable
fun PlayerControls(
    state: PlayerUiState,
    actions: PlayerControlActions,
    playPauseFocusRequester: FocusRequester,
    modifier: Modifier = Modifier,
    currentPositionMs: Long = 0L,
    durationMs: Long = 0L,
    bufferedPositionMs: Long = 0L,
    /** Button the cursor returns to when a sheet opened from here closes. */
    lastAction: MutableState<String> = remember { mutableStateOf(PlayAction) },
    menuFocusRequester: FocusRequester = remember { FocusRequester() },
    /** The Skip button, while it is on screen: it sits between the bar and the top row. */
    skipFocusRequester: FocusRequester? = null,
) {
    val backFocusRequester = remember { FocusRequester() }
    val scrubberFocusRequester = remember { FocusRequester() }
    val hasEpisodes = PlayerNextEpisodeRules.isSeriesLikeContentType(state.contentType)
    val streamLabel = state.currentStreamName?.cleanPlayerStreamLabel()
    val selectedSubtitleLabel = state.subtitleTracks
        .firstOrNull { it.index == state.selectedSubtitleTrackIndex || it.isSelected }
        ?.let { track ->
            val language = subtitleLanguageNameForControls(track.language, track.name)
            val format = subtitleCodecTagForControls(track.codec, track.name)
            listOfNotNull(language, format).joinToString(" ")
        }
        ?: state.selectedAddonSubtitle?.getDisplayLanguage()
        ?: "Subtitles off"
    val selectedAudioLabel = state.audioTracks
        .firstOrNull { it.index == state.selectedAudioTrackIndex || it.isSelected }
        ?.let(::audioTrackUiLabel)
        ?: "Audio"
    val showPausedMeta = !state.isPlaying
    val clockText = rememberClockText(state.osdClockEnabled)
    val endsAtText = rememberEndsAtText(
        enabled = state.osdClockEnabled,
        currentPositionMs = currentPositionMs,
        durationMs = durationMs,
    )
    Box(
        modifier = modifier
            .fillMaxSize()
            .background(
                // Paused text sits on a video frame of unknown brightness; the side shade keeps it
                // readable without outlining every letter.
                Brush.horizontalGradient(
                    0f to SlugYardPalette.Canvas.copy(alpha = if (showPausedMeta) .86f else 0f),
                    0.66f to Color.Transparent,
                ),
            )
            .background(
                Brush.verticalGradient(
                    0f to SlugYardPalette.Canvas.copy(alpha = .72f),
                    0.28f to Color.Transparent,
                    0.72f to Color.Transparent,
                    1f to SlugYardPalette.Canvas.copy(alpha = .94f),
                ),
            )
            .padding(
                start = SlugYardTvMetrics.ScreenHorizontalInset,
                end = SlugYardTvMetrics.ScreenHorizontalInset,
                // Keep bottom chrome closer to the bezel — large vertical inset made the
                // scrubber/action row float uncannily high over the video.
                top = SlugYardTvMetrics.ScreenVerticalInset,
                bottom = 20.dp,
            ),
    ) {
        Row(
            modifier = Modifier.align(Alignment.TopStart).fillMaxWidth(),
            verticalAlignment = Alignment.Top,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(16.dp),
                modifier = Modifier.weight(1f),
            ) {
                TvButton(
                    label = "Back",
                    onClick = actions.onBack,
                    icon = Icons.AutoMirrored.Filled.ArrowBack,
                    focusRequester = backFocusRequester,
                    modifier = Modifier.focusProperties { down = scrubberFocusRequester },
                )
                if (!showPausedMeta) {
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            text = state.contentName ?: state.title,
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold,
                            color = SlugYardPalette.OnCanvas,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        streamLabel?.let {
                            Text(
                                it,
                                color = SlugYardPalette.OnCanvasMuted,
                                style = MaterialTheme.typography.bodyMedium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }
            if (clockText != null) {
                Column(horizontalAlignment = Alignment.End) {
                    Text(clockText, style = MaterialTheme.typography.titleMedium, color = Color.White)
                    endsAtText?.let {
                        Text(it, style = MaterialTheme.typography.bodyMedium, color = SlugYardPalette.OnCanvasMuted)
                    }
                }
            }
        }

        // Same information the old pause screen had: logo, episode, ratings and synopsis.
        if (showPausedMeta) {
            Column(
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .width(480.dp)
                    .padding(bottom = 122.dp),
            ) {
                val heading = state.contentName ?: state.title
                TitleLogo(
                    logoUrl = state.logo?.takeIf { it.isNotBlank() } ?: titleLogoUrl(state.currentVideoId),
                    title = heading,
                    modifier = Modifier.width(320.dp).height(92.dp),
                )
                Spacer(Modifier.height(12.dp))
                val episodeName = state.title.takeIf { it.isNotBlank() && it != state.contentName }
                val episodeLine = listOfNotNull(
                    state.currentSeason?.let { season -> state.currentEpisode?.let { "S$season E$it" } },
                    episodeName,
                ).joinToString("  ")
                if (episodeLine.isNotBlank()) {
                    Text(
                        episodeLine,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = Color.White,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Spacer(Modifier.height(4.dp))
                }
                val ratings = listOfNotNull(
                    state.imdbRating?.takeIf { it > 0f }?.let { "IMDb ${formatPlayerRating(it.toDouble())}" },
                    state.tmdbVoteAverage?.takeIf { it > 0.0 }?.let { "TMDB ${formatPlayerRating(it)}" },
                ).joinToString("   ")
                if (ratings.isNotBlank()) {
                    Text(
                        ratings,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = SlugYardPalette.Accent,
                    )
                    Spacer(Modifier.height(6.dp))
                }
                state.description?.takeIf { it.isNotBlank() }?.let {
                    Text(
                        it,
                        style = MaterialTheme.typography.bodyLarge,
                        color = Color(0xFFE2E2E4),
                        maxLines = 4,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }

        Column(
            modifier = Modifier.align(Alignment.BottomStart).fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            PlayerScrubber(
                currentPositionMs = currentPositionMs,
                durationMs = durationMs,
                bufferedPositionMs = bufferedPositionMs,
                previewPositionMs = state.pendingPreviewSeekPosition,
                onSeekPreview = actions.onSeekPreview,
                onSeekCommit = actions.onSeekCommit,
                onConfirm = {
                    // OK on the bar also plays/pauses, committing any scrub in progress first.
                    if (state.pendingPreviewSeekPosition != null) actions.onSeekCommit()
                    actions.onPlayPause()
                },
                focusRequester = scrubberFocusRequester,
                upFocusRequester = skipFocusRequester ?: backFocusRequester,
                downFocusRequester = playPauseFocusRequester,
                modifier = Modifier.fillMaxWidth(),
            )
            fun opens(name: String, open: () -> Unit): () -> Unit = {
                lastAction.value = name
                open()
            }
            fun entry(name: String): Modifier =
                if (lastAction.value == name) Modifier.focusRequester(playPauseFocusRequester) else Modifier
            // Every control is a labelled button that also shows its current value. The row
            // scrolls, so long track names never push a control off screen.
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .focusProperties { up = scrubberFocusRequester }
                    .focusGroup(),
                horizontalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                PlayerAction(
                    icon = if (state.isPlaying) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                    label = if (state.isPlaying) "Pause" else "Play",
                    onClick = actions.onPlayPause,
                    upFocusRequester = scrubberFocusRequester,
                    modifier = entry(PlayAction).focusRequester(menuFocusRequester),
                )
                PlayerAction(Icons.Filled.Subtitles, selectedSubtitleLabel, opens("subtitles", actions.onSubtitles), scrubberFocusRequester, "Subtitles: $selectedSubtitleLabel", entry("subtitles"))
                PlayerAction(Icons.Filled.Audiotrack, selectedAudioLabel, opens("audio", actions.onAudio), scrubberFocusRequester, "Audio: $selectedAudioLabel", entry("audio"))
                if (hasEpisodes) {
                    PlayerAction(Icons.AutoMirrored.Filled.PlaylistPlay, "Episodes", opens("episodes", actions.onEpisodes), scrubberFocusRequester, modifier = entry("episodes"))
                }
                PlayerAction(Icons.Filled.SwapHoriz, "Versions", opens("versions", actions.onSources), scrubberFocusRequester, modifier = entry("versions"))
                val pictureLabel = stringResource(state.aspectMode.labelResId)
                PlayerAction(Icons.Filled.AspectRatio, pictureLabel, actions.onToggleAspectRatio, scrubberFocusRequester, "Picture size: $pictureLabel")
                val speedLabel = "${state.playbackSpeed.toString().removeSuffix(".0")}×"
                PlayerAction(Icons.Filled.Speed, speedLabel, opens("speed", actions.onSpeed), scrubberFocusRequester, "Speed: $speedLabel", entry("speed"))
                PlayerAction(Icons.Filled.Replay, "Restart", actions.onStartOver, scrubberFocusRequester)
            }
        }
    }
}

@Composable
private fun PlayerAction(
    icon: ImageVector,
    label: String,
    onClick: () -> Unit,
    upFocusRequester: FocusRequester,
    description: String = label,
    modifier: Modifier = Modifier,
) {
    val interactions = remember { MutableInteractionSource() }
    val focused by interactions.collectIsFocusedAsState()
    val content = if (focused) SlugYardPalette.OnFocus else SlugYardPalette.OnCanvas
    Row(
        modifier = modifier
            .focusProperties { up = upFocusRequester }
            .height(42.dp)
            .clip(RoundedCornerShape(SlugYardTvMetrics.ButtonCornerRadius))
            .background(if (focused) SlugYardPalette.FocusRing else Color.Transparent)
            .clickable(interactionSource = interactions, indication = null, onClick = onClick)
            .semantics { contentDescription = description; role = Role.Button }
            .padding(horizontal = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Icon(icon, contentDescription = null, tint = content, modifier = Modifier.size(20.dp))
        Text(
            label.take(22),
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.SemiBold,
            color = content,
            maxLines = 1,
        )
    }
}

/**
 * Focusable, D-pad-scrubbable transport bar. LEFT/RIGHT while focused preview-seeks in
 * accelerating steps (repeat-aware); releasing the key commits the seek. This is the primary
 * fine-grained seek entry point for the rewrite controls -- the Rewind10/Forward10 buttons only
 * cover fixed 10s jumps.
 */
@Composable
private fun PlayerScrubber(
    currentPositionMs: Long,
    durationMs: Long,
    bufferedPositionMs: Long,
    previewPositionMs: Long?,
    onSeekPreview: (Long) -> Unit,
    onSeekCommit: () -> Unit,
    onConfirm: () -> Unit = {},
    focusRequester: FocusRequester,
    upFocusRequester: FocusRequester? = null,
    downFocusRequester: FocusRequester? = null,
    leftFocusRequester: FocusRequester? = null,
    modifier: Modifier = Modifier,
) {
    var isFocused by remember { mutableStateOf(false) }
    val displayPositionMs = previewPositionMs ?: currentPositionMs
    val progress = if (durationMs > 0) (displayPositionMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f) else 0f
    val bufferedProgress = if (durationMs > 0) {
        (bufferedPositionMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f)
    } else 0f
    val isScrubbing = previewPositionMs != null
    val animatedProgress by animateFloatAsState(
        progress,
        animationSpec = if (isScrubbing) tween(0) else tween(150),
        label = "scrubber progress",
    )
    val trackHeight = if (isFocused) 8.dp else 5.dp

    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxWidth()
                .height(22.dp)
                .focusRequester(focusRequester)
                .then(
                    if (upFocusRequester != null || downFocusRequester != null || leftFocusRequester != null) {
                        Modifier.focusProperties {
                            upFocusRequester?.let { up = it }
                            downFocusRequester?.let { down = it }
                            leftFocusRequester?.let { left = it }
                        }
                    } else Modifier
                )
                .onFocusChanged { isFocused = it.isFocused }
                .focusable()
                .onPreviewKeyEvent { keyEvent ->
                    val native = keyEvent.nativeKeyEvent
                    if (native.action == AndroidKeyEvent.ACTION_UP) {
                        when (native.keyCode) {
                            AndroidKeyEvent.KEYCODE_DPAD_LEFT, AndroidKeyEvent.KEYCODE_DPAD_RIGHT -> {
                                if (isScrubbing) onSeekCommit()
                                true
                            }
                            AndroidKeyEvent.KEYCODE_DPAD_CENTER,
                            AndroidKeyEvent.KEYCODE_ENTER,
                            AndroidKeyEvent.KEYCODE_NUMPAD_ENTER,
                            -> {
                                onConfirm()
                                true
                            }
                            else -> false
                        }
                    } else if (native.action == AndroidKeyEvent.ACTION_DOWN) {
                        when (native.keyCode) {
                            AndroidKeyEvent.KEYCODE_DPAD_LEFT, AndroidKeyEvent.KEYCODE_DPAD_RIGHT -> {
                                val repeatCount = native.repeatCount
                                val stepMs = when {
                                    repeatCount >= 8 -> 30_000L
                                    repeatCount >= 3 -> 20_000L
                                    else -> 10_000L
                                }
                                val isLeft = native.keyCode == AndroidKeyEvent.KEYCODE_DPAD_LEFT
                                onSeekPreview(if (isLeft) -stepMs else stepMs)
                                true
                            }
                            AndroidKeyEvent.KEYCODE_DPAD_CENTER,
                            AndroidKeyEvent.KEYCODE_ENTER,
                            AndroidKeyEvent.KEYCODE_NUMPAD_ENTER,
                            -> true
                            else -> false
                        }
                    } else {
                        false
                    }
                },
            contentAlignment = Alignment.CenterStart,
        ) {
            val trackWidth = maxWidth
            Box(
                modifier = Modifier
                    .align(Alignment.CenterStart)
                    .fillMaxWidth()
                    .height(trackHeight)
                    .clip(RoundedCornerShape(50)),
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(SlugYardPalette.OnCanvasMuted.copy(alpha = .28f)),
                )
                Box(
                    modifier = Modifier
                        .fillMaxWidth(bufferedProgress)
                        .fillMaxHeight()
                        .background(SlugYardPalette.OnCanvasMuted.copy(alpha = .5f)),
                )
                Box(
                    modifier = Modifier
                        .fillMaxWidth(animatedProgress)
                        .fillMaxHeight()
                        .background(if (isScrubbing) SlugYardPalette.OnCanvas else SlugYardPalette.Accent),
                )
            }
            if (isFocused) {
                Box(
                    modifier = Modifier
                        .align(Alignment.CenterStart)
                        .offset(x = trackWidth * animatedProgress - 10.dp)
                        .size(20.dp)
                        .clip(CircleShape)
                        .background(SlugYardPalette.FocusRing),
                )
            }
        }
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(
                text = formatPlayerTime(displayPositionMs),
                color = if (isScrubbing) SlugYardPalette.OnCanvas else SlugYardPalette.OnCanvasMuted,
                style = MaterialTheme.typography.labelLarge,
            )
            Text(
                text = if (durationMs > 0L) "${formatPlayerTime((durationMs - displayPositionMs).coerceAtLeast(0L))} left" else "",
                color = SlugYardPalette.OnCanvasMuted,
                style = MaterialTheme.typography.labelMedium,
            )
        }
    }
}

private fun formatPlayerRating(value: Double): String = String.format(Locale.US, "%.1f", value)

private fun String.cleanPlayerStreamLabel(): String =
    replace(Regex("[\\r\\n\\t]+"), " ")
        .replace(Regex("[\\uD800-\\uDBFF][\\uDC00-\\uDFFF]"), "")
        .replace(Regex("\\s+"), " ")
        .trim()
        .take(96)
        .ifBlank { "Selected stream" }

private fun formatPlayerTime(millis: Long): String {
    if (millis <= 0) return "0:00"
    val totalSeconds = TimeUnit.MILLISECONDS.toSeconds(millis)
    val hours = totalSeconds / 3600
    val minutes = (totalSeconds % 3600) / 60
    val seconds = totalSeconds % 60
    return if (hours > 0) {
        String.format("%d:%02d:%02d", hours, minutes, seconds)
    } else {
        String.format("%d:%02d", minutes, seconds)
    }
}

@Composable
private fun rememberClockText(enabled: Boolean): String? {
    if (!enabled) return null
    var now by remember { mutableStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) {
        while (true) {
            now = System.currentTimeMillis()
            kotlinx.coroutines.delay(30_000)
        }
    }
    return SimpleDateFormat("h:mm a", Locale.getDefault()).format(Date(now))
}

@Composable
private fun rememberEndsAtText(enabled: Boolean, currentPositionMs: Long, durationMs: Long): String? {
    if (!enabled || durationMs <= 0L) return null
    val remaining = (durationMs - currentPositionMs).coerceAtLeast(0L)
    val end = Calendar.getInstance().apply { timeInMillis = System.currentTimeMillis() + remaining }
    val formatted = SimpleDateFormat("h:mm a", Locale.getDefault()).format(end.time)
    return "Ends at $formatted"
}

private fun subtitleLanguageNameForControls(language: String?, fallback: String): String {
    language?.takeIf(String::isNotBlank)?.let { return languageCodeToName(it) }
    return if (fallback.matches(Regex("[A-Za-z]{2,3}([_-][A-Za-z0-9]{2,4})?"))) {
        languageCodeToName(fallback)
    } else {
        fallback
    }
}

private fun subtitleCodecTagForControls(codec: String?, name: String?): String? {
    val haystack = listOfNotNull(codec, name).joinToString(" ").lowercase(Locale.US)
    return when {
        "pgs" in haystack || "sup" in haystack || "hdmv" in haystack -> "PGS"
        "ass" in haystack || "ssa" in haystack -> "ASS"
        "srt" in haystack || "subrip" in haystack -> "SRT"
        "vtt" in haystack || "webvtt" in haystack -> "VTT"
        "ttml" in haystack -> "TTML"
        "dvb" in haystack -> "DVB"
        codec.isNullOrBlank() -> null
        else -> codec.substringAfterLast('/').uppercase(Locale.US).take(8)
    }
}
