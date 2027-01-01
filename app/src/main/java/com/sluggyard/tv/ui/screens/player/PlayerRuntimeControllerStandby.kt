package com.sluggyard.tv.ui.screens.player

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.SystemClock
import android.util.Log
import com.sluggyard.tv.R
import com.sluggyard.tv.core.debrid.DirectDebridResolveResult
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Coming back to a paused title after the TV was off.
 *
 * After a long stop nothing about the old player can be trusted: its sockets are dead, its signed
 * link may have expired, the decoder was probably reclaimed, and Wi-Fi often needs several seconds
 * after wake. Reusing it failed, burned two quick retries before the network was back, and ended
 * on an error screen. So the first Play after a long stop opens the title afresh, with a new link,
 * at the same spot. Nothing starts until the viewer presses Play.
 */
internal const val STALE_AFTER_STOP_MS = 10 * 60_000L
private const val NETWORK_WAIT_MS = 25_000L
private const val LINK_REFRESH_TIMEOUT_MS = 15_000L

/** [stoppedAtMs] and [nowMs] are elapsedRealtime, which keeps counting while the device sleeps. */
internal fun isStaleAfterStop(stoppedAtMs: Long, nowMs: Long): Boolean =
    stoppedAtMs > 0L && nowMs - stoppedAtMs >= STALE_AFTER_STOP_MS

/** Remembers when and where playback stopped. Call for every pause, from the viewer or the system. */
internal fun PlayerRuntimeController.notePlaybackStopped() {
    if (stoppedAtElapsedMs == 0L) stoppedAtElapsedMs = SystemClock.elapsedRealtime()
    currentPlaybackPositionMs()?.takeIf { it > 0L }?.let { stoppedPositionMs = it }
}

internal fun PlayerRuntimeController.clearPlaybackStopped() {
    stoppedAtElapsedMs = 0L
    stoppedPositionMs = 0L
    needsFreshStart = false
}

/** Handles a Play press when the old player cannot be trusted. Returns false to play normally. */
internal fun PlayerRuntimeController.resumeWithFreshPlayerIfStale(): Boolean {
    if (standbyResumeJob?.isActive == true) return true
    val stale = needsFreshStart || isStaleAfterStop(stoppedAtElapsedMs, SystemClock.elapsedRealtime())
    if (!stale) return false
    if (isTorrentStream) {
        // Peer-to-peer streams are served by a local process; only a released player needs help.
        if (!needsFreshStart) return false
        clearPlaybackStopped()
        onEvent(PlayerEvent.OnRetry)
        return true
    }
    if (currentStreamUrl.isBlank()) return false

    val resumeAt = currentPlaybackPositionMs()?.takeIf { it > 0L } ?: stoppedPositionMs
    val infoHash = currentInfoHash?.takeIf { it.isNotBlank() }
    clearPlaybackStopped()
    userPausedManually = false
    errorRetryJob?.cancel()
    streamRelinkJob?.cancel()
    resetErrorRetryState()
    val generation = ++playbackRecoveryGeneration
    Log.i(PlayerRuntimeController.TAG, "STANDBY: opening afresh at ${resumeAt}ms")
    standbyResumeJob = scope.launch {
        _uiState.update {
            it.copy(
                error = null,
                isBuffering = true,
                showLoadingOverlay = true,
                showPauseOverlay = false,
                loadingMessage = context.getString(R.string.player_loading_resuming),
            )
        }
        // Opening anything without a network only produces an error screen. Back still leaves.
        while (!awaitNetwork()) {
            _uiState.update { it.copy(loadingMessage = context.getString(R.string.player_loading_waiting_network)) }
        }
        // Closing a secure connection writes to the network, which Android forbids on the main thread.
        withContext(Dispatchers.IO) { ExoPlayerPerformanceHelper.sharedConnectionPool.evictAll() }
        val freshUrl = infoHash?.let { hash ->
            withTimeoutOrNull(LINK_REFRESH_TIMEOUT_MS) {
                try {
                    directDebridResolver.relinkPlaybackStream(
                        infoHash = hash,
                        fileIdx = currentFileIdx ?: _uiState.value.currentStreamFileIdx,
                        filename = currentFilename,
                        season = currentSeason,
                        episode = currentEpisode,
                        trackers = currentTorrentSources ?: navigationArgs.torrentTrackers,
                    )
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    null
                }
            }
        }.let { it as? DirectDebridResolveResult.Success }?.url?.takeIf(String::isNotBlank)
        // Another source or episode was chosen while this was waiting.
        if (playbackRecoveryGeneration != generation) return@launch

        // No fresh link is not fatal: the old one often still works, and if it does not, the
        // normal error path replaces the source.
        val url = freshUrl ?: currentStreamUrl
        currentStreamUrl = url
        releasePlayer(flushPlaybackState = false)
        _uiState.update {
            it.copy(currentStreamUrl = url, pendingSeekPosition = resumeAt.takeIf { at -> at > 0L })
        }
        initializePlayer(url = url, headers = currentHeaders)
    }
    return true
}

/** Stops any repair in progress. Returns true when there was one. */
internal fun PlayerRuntimeController.cancelPlaybackRecovery(): Boolean {
    val jobs = listOfNotNull(standbyResumeJob, errorRetryJob, streamRelinkJob, deferredPlayerRecoveryJob)
        .filter { it.isActive }
    jobs.forEach { it.cancel() }
    playbackRecoveryGeneration++
    return jobs.isNotEmpty()
}

/**
 * libmpv reports no error when a link dies mid-title; the picture just stops. Notices that the
 * position has not moved for [STALL_MS] although it should, at most [MAX_RECOVERIES] times until
 * playback has properly moved on.
 */
internal class MpvStallTracker {
    enum class Action { RECOVER, GIVE_UP }

    private var lastPositionMs = -1L
    private var lastMovedAtMs = 0L
    private var stalledAtPositionMs = -1L
    private var recoveries = 0

    fun sample(positionMs: Long, nowMs: Long, shouldBePlaying: Boolean): Boolean {
        if (!shouldBePlaying || positionMs != lastPositionMs) {
            lastPositionMs = positionMs
            lastMovedAtMs = nowMs
            if (kotlin.math.abs(positionMs - stalledAtPositionMs) > HEALTHY_PROGRESS_MS) recoveries = 0
            return false
        }
        if (nowMs - lastMovedAtMs < STALL_MS) return false
        lastMovedAtMs = nowMs
        stalledAtPositionMs = positionMs
        recoveries++
        return true
    }

    fun nextAction(): Action = if (recoveries > MAX_RECOVERIES) Action.GIVE_UP else Action.RECOVER

    companion object {
        const val STALL_MS = 35_000L
        const val MAX_RECOVERIES = 2
        private const val HEALTHY_PROGRESS_MS = 60_000L
    }
}

internal fun PlayerRuntimeController.recoverStalledMpv() {
    if (isTorrentStream) return
    if (mpvStall.nextAction() == MpvStallTracker.Action.RECOVER) {
        Log.w(PlayerRuntimeController.TAG, "MPV_STALL: no progress, reopening with a fresh link")
        needsFreshStart = true
        resumeWithFreshPlayerIfStale()
    } else {
        // Surfacing the error lets the host switch to the next best source.
        _uiState.update {
            it.copy(
                error = context.getString(R.string.player_error_mpv_playback_failed),
                isBuffering = false,
                showLoadingOverlay = false,
            )
        }
    }
}

/** Waits until the device has a usable network, or gives up after a bounded time. */
internal suspend fun PlayerRuntimeController.awaitNetwork(): Boolean =
    withTimeoutOrNull(NETWORK_WAIT_MS) {
        while (!hasUsableNetwork(context)) delay(300)
        true
    } ?: false

private fun hasUsableNetwork(context: Context): Boolean = runCatching {
    val manager = context.getSystemService(ConnectivityManager::class.java) ?: return true
    val capabilities = manager.getNetworkCapabilities(manager.activeNetwork) ?: return false
    capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
}.getOrDefault(true)
