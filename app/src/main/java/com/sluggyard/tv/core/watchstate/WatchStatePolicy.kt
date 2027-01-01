package com.sluggyard.tv.core.watchstate

import java.time.LocalDate

const val STARTED_PROGRESS_FRACTION = 0.02
/** Finished for any title. Reaching this ends the mid-stream row and advances to the next episode. */
const val COMPLETED_PROGRESS_FRACTION = 0.95
/** Finished already at this fraction when only the credits ([CREDITS_REMAINING_MS]) are left. */
const val COMPLETED_IN_CREDITS_FRACTION = 0.90
const val CREDITS_REMAINING_MS = 3 * 60_000L
const val PASSIVE_COMPLETION_SEED_FRACTION = 0.98

/**
 * Absolute floor for "started". 2% of a 2h film is ~2.5 minutes, so a short sample never showed
 * up in Continue Watching at all. Ten seconds of real playback is a deliberate watch.
 */
const val STARTED_MIN_POSITION_MS = 10_000L

/** Input needed to decide whether a movie belongs in Continue Watching. */
data class MovieResumeEvidence(
    val savedPositionMs: Long = 0,
    val durationMs: Long? = null,
    val explicitRemoteProgressFraction: Double? = null,
    val passiveRemoteHistoryOnly: Boolean = false,
    val manuallyMarkedWatched: Boolean = false,
)

/** A deliberately small, shared description of an episode's availability. */
data class EpisodeAvailability(
    val season: Int?,
    val episode: Int?,
    val releaseDate: LocalDate? = null,
    val explicitlyUnavailable: Boolean = false,
)

/**
 * Clean-room watch-state rules shared by Home, Details, badges, and Trakt reconciliation.
 *
 * Release dates are date-only values by the time they reach this policy. Callers must parse
 * dates in the device timezone; an absent or unparseable date is represented by null and remains
 * watchable, exactly as the product behavior requires.
 */
object WatchStatePolicy {
    fun isStartedButIncomplete(progressFraction: Double?): Boolean =
        progressFraction != null &&
            progressFraction >= STARTED_PROGRESS_FRACTION &&
            progressFraction < COMPLETED_PROGRESS_FRACTION

    /**
     * Position-aware form of [isStartedButIncomplete]: either the percentage threshold or the
     * absolute [STARTED_MIN_POSITION_MS] floor qualifies a checkpoint for Continue Watching.
     */
    fun isStartedButIncomplete(positionMs: Long, durationMs: Long): Boolean {
        if (durationMs <= 0L) return false
        val fraction = positionMs.toDouble() / durationMs
        if (isCompleted(fraction, durationMs)) return false
        return fraction >= STARTED_PROGRESS_FRACTION || positionMs >= STARTED_MIN_POSITION_MS
    }

    /**
     * The one definition of "finished", used by the player, Continue Watching, Details and sync.
     * Two different cut-offs used to leave a title both watched and resumable a minute from its end.
     */
    fun isCompleted(progressFraction: Double?, durationMs: Long = 0L): Boolean {
        if (progressFraction == null) return false
        if (progressFraction >= COMPLETED_PROGRESS_FRACTION) return true
        return durationMs > 0L &&
            progressFraction >= COMPLETED_IN_CREDITS_FRACTION &&
            (1.0 - progressFraction) * durationMs <= CREDITS_REMAINING_MS
    }

    fun isTrustedPassiveCompletionSeed(progressFraction: Double?): Boolean =
        progressFraction != null && progressFraction >= PASSIVE_COMPLETION_SEED_FRACTION

    fun shouldResumeMovie(evidence: MovieResumeEvidence): Boolean {
        if (evidence.manuallyMarkedWatched) return false

        val localProgress = evidence.durationMs
            ?.takeIf { it > 0 }
            ?.let { evidence.savedPositionMs.toDouble() / it }
        val knownProgress = evidence.explicitRemoteProgressFraction ?: localProgress
        if (isStartedButIncomplete(knownProgress)) return true
        if (isCompleted(knownProgress)) return false

        // A direct local position or explicit remote in-progress value may be resumed even when a
        // duration is unavailable. Passive watch-history alone never manufactures a resume item.
        return !evidence.passiveRemoteHistoryOnly &&
            (evidence.savedPositionMs > 0 || (evidence.explicitRemoteProgressFraction ?: 0.0) > 0.0)
    }

    /**
     * Removes every episode in a season when its first numbered episode is unavailable or has a
     * future calendar date. This is a season-level cutoff, not a per-episode filter.
     */
    fun watchableEpisodes(
        episodes: List<EpisodeAvailability>,
        today: LocalDate,
    ): List<EpisodeAvailability> {
        val blockedSeasons = episodes
            .filter { it.season != null && it.episode != null }
            .groupBy { it.season!! }
            .filterValues { seasonEpisodes ->
                val first = seasonEpisodes.minByOrNull { it.episode!! } ?: return@filterValues false
                first.explicitlyUnavailable || first.releaseDate?.isAfter(today) == true
            }
            .keys

        return episodes.filter { episode -> episode.season !in blockedSeasons }
    }
}
