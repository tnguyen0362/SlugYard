package com.sluggyard.tv.ui.screens.player

import android.os.SystemClock
import kotlinx.coroutines.flow.update

/**
 * Mid-playback starvation detection. Network-starved playback (debrid CDN congestion,
 * a too-heavy encode for the connection, or a re-downloading torrent) otherwise grinds
 * forever — rebuffering in short bursts for the entire runtime. When sustained starvation
 * is detected we surface a one-tap offer to switch to a lighter source instead.
 *
 * Trigger conditions (post-first-frame):
 *  - a single continuous stall of at least [STARVATION_CONTINUOUS_TRIGGER_MS], or
 *  - cumulative starvation of [STARVATION_WINDOW_MIN_TOTAL_MS] inside a rolling
 *    [STARVATION_WINDOW_MS] window.
 *
 * A pause that begins DURING a stall extends the open episode instead of closing it
 * (capped at [STARVATION_PAUSE_EXTENSION_CAP_MS]): pause-buffer-resume is the canonical
 * viewer response to starvation — play a minute, stall, pause 15 seconds to buffer,
 * repeat — and must count as distress time, not as recovery. Pauses with no stall in
 * progress never open an episode, so ordinary breaks cost nothing.
 */
private const val STARVATION_CONTINUOUS_TRIGGER_MS = 20_000L
private const val STARVATION_WINDOW_MS = 6 * 60_000L
private const val STARVATION_WINDOW_MIN_TOTAL_MS = 30_000L
private const val STARVATION_PAUSE_EXTENSION_CAP_MS = 45_000L
/** Sub-2s episodes are seek/startup noise and never count toward the windowed trigger. */
private const val STARVATION_MIN_EPISODE_MS = 2_000L
private const val STARVATION_DISMISS_SNOOZE_MS = 10 * 60_000L
private const val STARVATION_AUTOHIDE_SNOOZE_MS = 4 * 60_000L
/** The offer hides itself once playback has been smooth this long — no point nagging. */
private const val STARVATION_AUTOHIDE_SMOOTH_MS = 45_000L

/**
 * Feed one playback-health sample (both engines sample ~1 Hz). [starving] must mean:
 * past first frame, playback is meant to be progressing, but the pipeline is starved
 * (ExoPlayer: STATE_BUFFERING with playWhenReady; MPV: paused-for-cache / core-idle
 * while playing and not at end of stream). [userPaused] is the viewer's pause intent.
 */
internal fun PlayerRuntimeController.notePlaybackStarvation(starving: Boolean, userPaused: Boolean) {
    val now = SystemClock.elapsedRealtime()
    val episodeOpen = starvationEpisodeStartedAtMs != 0L
    if (starving) {
        if (!episodeOpen) starvationEpisodeStartedAtMs = now
        // Actively starving again — any pause bookkeeping is superseded.
        starvationPauseStartedAtMs = 0L
    } else if (episodeOpen) {
        if (userPaused) {
            if (starvationPauseStartedAtMs == 0L) starvationPauseStartedAtMs = now
            val pauseMs = now - starvationPauseStartedAtMs
            if (pauseMs >= STARVATION_PAUSE_EXTENSION_CAP_MS) {
                // Pause ran long — count the stall plus the capped pause, then close.
                closeStarvationEpisode(starvationPauseStartedAtMs + STARVATION_PAUSE_EXTENSION_CAP_MS)
            }
            // else: episode stays open through the buffering pause.
        } else {
            closeStarvationEpisode(now)
        }
    }
    evaluateStarvationOffer(now, starving, userPaused)
}

private fun PlayerRuntimeController.closeStarvationEpisode(endAtMs: Long) {
    val durationMs = (endAtMs - starvationEpisodeStartedAtMs).coerceAtLeast(0L)
    starvationEpisodeStartedAtMs = 0L
    starvationPauseStartedAtMs = 0L
    if (durationMs < STARVATION_MIN_EPISODE_MS) return
    starvationEpisodeLog.addLast(endAtMs to durationMs)
}

private fun PlayerRuntimeController.pruneStarvationLog(now: Long) {
    val cutoff = now - STARVATION_WINDOW_MS
    while (!starvationEpisodeLog.isEmpty() && starvationEpisodeLog.first().first < cutoff) {
        starvationEpisodeLog.removeFirst()
    }
}

private fun PlayerRuntimeController.evaluateStarvationOffer(now: Long, starving: Boolean, userPaused: Boolean) {
    val state = _uiState.value
    if (state.error != null || state.playbackEnded) return

    if (state.showStarvationFallbackOffer) {
        // Auto-hide once playback has been smooth for a sustained stretch; snooze briefly
        // so oscillating starvation doesn't make the prompt flicker in and out. Time spent
        // user-paused neither accrues nor resets the smooth clock.
        if (!starving && !userPaused) {
            if (starvationSmoothSinceMs == 0L) starvationSmoothSinceMs = now
            if (now - starvationSmoothSinceMs >= STARVATION_AUTOHIDE_SMOOTH_MS) {
                starvationOfferSnoozedUntilMs = now + STARVATION_AUTOHIDE_SNOOZE_MS
                starvationSmoothSinceMs = 0L
                resetStarvationWindow()
                _uiState.update { it.copy(showStarvationFallbackOffer = false) }
            }
        } else if (starving) {
            starvationSmoothSinceMs = 0L
        }
        return
    }
    starvationSmoothSinceMs = 0L

    if (now < starvationOfferSnoozedUntilMs) return
    // Seek/scrub-induced buffering is user-caused, not starvation — suppress while seeking.
    if (suppressBufferingUiForSeek || pendingPreviewSeekPosition != null) return

    val ongoingMs = if (starvationEpisodeStartedAtMs != 0L) {
        (now - starvationEpisodeStartedAtMs).coerceAtLeast(0L)
    } else {
        0L
    }
    val continuousHit = ongoingMs >= STARVATION_CONTINUOUS_TRIGGER_MS

    pruneStarvationLog(now)
    var windowTotalMs = 0L
    for (entry in starvationEpisodeLog) {
        windowTotalMs += entry.second
    }
    val windowHit = windowTotalMs >= STARVATION_WINDOW_MIN_TOTAL_MS
    if (!continuousHit && !windowHit) return

    android.util.Log.i(
        PlayerRuntimeController.TAG,
        "STARVATION: offer fallback continuousMs=$ongoingMs " +
            "windowTotalMs=$windowTotalMs windowEpisodes=${starvationEpisodeLog.size} " +
            "host=${runCatching { java.net.URI(currentStreamUrl).host }.getOrNull()}",
    )
    resetStarvationWindow()
    _uiState.update { it.copy(showStarvationFallbackOffer = true) }
}

private fun PlayerRuntimeController.resetStarvationWindow() {
    starvationEpisodeLog.clear()
}

internal fun PlayerRuntimeController.dismissStarvationFallbackOffer(snooze: Boolean) {
    if (snooze) {
        starvationOfferSnoozedUntilMs = SystemClock.elapsedRealtime() + STARVATION_DISMISS_SNOOZE_MS
    }
    starvationSmoothSinceMs = 0L
    resetStarvationWindow()
    _uiState.update { it.copy(showStarvationFallbackOffer = false) }
}

/** New stream / reinitialization — starvation history belongs to the previous stream. */
internal fun PlayerRuntimeController.resetStarvationTracking() {
    starvationEpisodeStartedAtMs = 0L
    starvationPauseStartedAtMs = 0L
    starvationSmoothSinceMs = 0L
    starvationOfferSnoozedUntilMs = 0L
    resetStarvationWindow()
    if (_uiState.value.showStarvationFallbackOffer) {
        _uiState.update { it.copy(showStarvationFallbackOffer = false) }
    }
}
