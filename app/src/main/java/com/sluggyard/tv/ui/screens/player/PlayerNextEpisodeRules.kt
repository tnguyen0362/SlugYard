package com.sluggyard.tv.ui.screens.player

import com.sluggyard.tv.core.watchstate.parseSeasonEpisodeFromVideoId
import com.sluggyard.tv.core.watchstate.seasonEpisodeLooksSeriesAbsolute
import com.sluggyard.tv.data.local.NextEpisodeThresholdMode
import com.sluggyard.tv.data.repository.SkipInterval
import com.sluggyard.tv.domain.model.Video
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.OffsetDateTime
import java.time.ZoneId

/**
 * Pure rules for "Up Next" autoplay: picking the next episode in a series and
 * deciding when the "Next episode" card should surface during playback.
 *
 * All functions are side-effect free so they can be unit-tested in isolation.
 */
object PlayerNextEpisodeRules {

    /**
     * Catalogs are not consistent about the label used for episodic content.
     * Anime arrives as `anime`, Trakt as `show`, and a source handoff as
     * `series`. Any of those must stay eligible for Up Next — a narrower set
     * clears the successor and the end-of-episode prompt never arms.
     */
    fun isSeriesLikeContentType(type: String?): Boolean =
        type?.trim()?.lowercase() in SERIES_LIKE_CONTENT_TYPES

    /**
     * Returns the strongest episode identity available from route state. Some
     * deep links omit season/episode fields even though the Stremio-style video
     * id still carries the trailing `:season:episode` pair.
     */
    fun resolveEpisodeIdentity(
        videoId: String?,
        season: Int?,
        episode: Int?,
    ): Pair<Int?, Int?> {
        val parsed = videoId?.let(::parseSeasonEpisodeFromVideoId)
        return (season ?: parsed?.first) to (episode ?: parsed?.second)
    }

    /**
     * Returns the episode that follows the current one, or `null` when there is no successor.
     *
     * Prefer [currentVideoId] (Stremio `show:S:E`) over meta `episode` numbers so season-local
     * player numbering still finds absolute-numbered anime metas (S2E9 vs meta 21).
     */
    fun resolveNextEpisode(
        videos: List<Video>,
        currentSeason: Int?,
        currentEpisode: Int,
        currentVideoId: String? = null,
    ): Video? {
        val ordered = orderedVideos(videos)
        if (ordered.isEmpty()) return null

        indexOfCurrentEpisode(ordered, currentSeason, currentEpisode, currentVideoId)
            ?.let { idx ->
                val next = ordered.getOrNull(idx + 1) ?: return null
                // Specials sort first. Finishing the last one must not start the show over at S1 E1.
                val leavesSpecials = ordered[idx].season == 0 && next.season != 0
                return next.takeUnless { leavesSpecials }
            }

        return null
    }

    /**
     * The number viewers and file names use for [video]: its place in its own season. Catalog
     * numbers can run across the whole show (S2 E21 for the ninth episode of season 2).
     */
    fun seasonLocalEpisode(videos: List<Video>, video: Video): Int? {
        val raw = video.episode ?: return null
        parseSeasonEpisodeFromVideoId(video.id)
            ?.takeIf { video.season == null || it.first == video.season }
            ?.let { return it.second }
        val season = video.season?.takeIf { it > 0 } ?: return raw
        val numbers = videos.filter { it.season == season }.mapNotNull { it.episode }
        return if (seasonEpisodeLooksSeriesAbsolute(numbers)) raw - numbers.min() + 1 else raw
    }

    /**
     * Episodes that come before the current one in watch order. Finishing an episode implies
     * the viewer is caught up to it, so these are marked watched alongside it.
     *
     * Specials (season 0) are only included when the current episode is itself a special;
     * they are optional side content, not part of the run the viewer has caught up on.
     */
    fun previousEpisodes(
        videos: List<Video>,
        currentSeason: Int?,
        currentEpisode: Int,
        currentVideoId: String? = null,
    ): List<Video> {
        val ordered = orderedVideos(videos)
        val idx = indexOfCurrentEpisode(ordered, currentSeason, currentEpisode, currentVideoId)
            ?: return emptyList()
        val currentIsSpecial = ordered[idx].season == 0
        return ordered.subList(0, idx).filter { video ->
            (video.season == 0) == currentIsSpecial
        }
    }

    /**
     * Decides whether the "Next episode" card should be visible at [positionMs].
     *
     * When outro / ending / credits skip-intervals are available, the card fires at
     * the earliest credits start — Up next owns the end of the episode (the Skip
     * outro button was removed; credits are covered by this card or the explicit
     * auto-skip-outro setting). Without outro data the user threshold is applied,
     * plus a remaining-time floor so titles missing IntroDB/AniSkip still surface
     * Up next before the file ends.
     */
    fun shouldShowNextEpisodeCard(
        positionMs: Long,
        durationMs: Long,
        skipIntervals: List<SkipInterval>,
        thresholdMode: NextEpisodeThresholdMode,
        thresholdPercent: Float,
        thresholdMinutesBeforeEnd: Float
    ): Boolean {
        val outros = skipIntervals.filter {
            isOutroLikeType(it.type) && SkipSegmentRules.isPlausible(it, durationMs)
        }

        if (outros.isNotEmpty()) {
            // Duration is not required for the outro-start path: skip intervals are already
            // absolute seconds into the playback.
            if (positionMs / 1_000.0 >= outros.minOf { it.startTime }) return true
            // Still allow an earlier user threshold if the viewer set a low one and there
            // is known duration (edge case for very late outros with a low %).
            if (durationMs > 0L &&
                crossesUserThreshold(
                    thresholdMode,
                    thresholdPercent,
                    thresholdMinutesBeforeEnd,
                    positionMs,
                    durationMs,
                )
            ) {
                return true
            }
            return false
        }

        if (durationMs <= 0L) return false
        if (crossesUserThreshold(thresholdMode, thresholdPercent, thresholdMinutesBeforeEnd, positionMs, durationMs)) {
            return true
        }
        // No IntroDB/AniSkip outro: still guarantee Up next before the file ends.
        // Use the larger of a fixed floor and a short percentage of runtime so both
        // short anime and long dramas get a visible window.
        val remainingMs = durationMs - positionMs
        val dynamicFloorMs = (durationMs * NO_OUTRO_REMAINING_FRACTION)
            .toLong()
            .coerceIn(NO_OUTRO_REMAINING_FALLBACK_MS, NO_OUTRO_REMAINING_FALLBACK_MAX_MS)
        return remainingMs in 0L..dynamicFloorMs
    }

    /** True for ending/credits segment labels from IntroDB / AniSkip / libass chapters. */
    fun isOutroLikeType(type: String): Boolean {
        val normalized = type.trim().lowercase()
        if (normalized in OUTRO_SEGMENT_TYPES) return true
        return "outro" in normalized ||
            "ending" in normalized ||
            "credits" in normalized ||
            normalized == "ed" ||
            "mixed-ed" in normalized
    }

    /**
     * Parses the release-date strings returned by upstream catalogs into a
     * [LocalDate]. Accepts ISO date, ISO instant, offset date-time, and local
     * date-time; returns `null` when nothing matches.
     */
    fun parseEpisodeReleaseDate(raw: String?): LocalDate? {
        val value = raw?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        return runCatching { LocalDate.parse(value) }.getOrNull()
            ?: runCatching { Instant.parse(value).atZone(ZoneId.systemDefault()).toLocalDate() }.getOrNull()
            ?: runCatching { OffsetDateTime.parse(value).toLocalDate() }.getOrNull()
            ?: runCatching { LocalDateTime.parse(value).toLocalDate() }.getOrNull()
    }

    /**
     * Returns `true` when an episode with the given release date has already
     * aired (or has no parseable date — treated as aired to avoid hiding
     * episodes with malformed metadata).
     */
    fun hasEpisodeAired(raw: String?, clock: Clock = Clock.systemDefaultZone()): Boolean {
        val aired = parseEpisodeReleaseDate(raw) ?: return true
        return !aired.isAfter(LocalDate.now(clock))
    }

    /**
     * libmpv is started with `keep-open=yes`, so EOF pauses on the last frame and
     * sets `eof-reached`. `time-pos` is often unavailable at that moment. Progress
     * is sampled once a second, and a 500ms "near duration" window can fall
     * between samples. Missing both signals leaves [playback ended] false, so the
     * end-of-episode prompt never appears.
     *
     * A missing `time-pos` counts as the end only when we had already ended, or
     * the last real position was inside one poll of the end. `eof-reached`
     * counts only when that playhead is also within [MPV_EOF_NEAR_END_MS] of a
     * known duration. keep-open leaves the flag set across a new load, and a
     * debrid link that dies mid-file sets it too; neither is a finished watch
     * when the playhead was just cleared or is still far from the end.
     * A seek backward clears a latched end.
     */
    fun resolveMpvPlaybackEnded(
        eofReached: Boolean,
        timePosMs: Long?,
        durationMs: Long,
        wasEnded: Boolean,
        lastTimePosMs: Long,
    ): Boolean {
        // A backward seek wins over a stale eof-reached flag. libmpv clears that
        // flag on seek, but the next progress sample can still observe the old
        // flag together with the new time-pos.
        val seekedBack = timePosMs != null &&
            lastTimePosMs > 0L &&
            timePosMs + MPV_SEEK_BACK_RESET_MS < lastTimePosMs
        if (seekedBack) return false
        if (eofReached) return mpvPlayheadNearEnd(timePosMs, lastTimePosMs, durationMs)
        if (timePosMs == null) {
            if (wasEnded) return true
            if (durationMs <= 0L || lastTimePosMs <= 0L) return false
            val gapMs = durationMs - lastTimePosMs
            return gapMs in 0L..(MPV_ENDED_TOLERANCE_MS + MPV_PROGRESS_POLL_MS)
        }
        if (durationMs <= 0L) return wasEnded
        return timePosMs >= durationMs - MPV_ENDED_TOLERANCE_MS
    }

    /**
     * True when the current or last reported playhead is inside the container-slack
     * window before [durationMs]. A zero last position (cleared for a new load)
     * is not near the end.
     */
    fun mpvPlayheadNearEnd(timePosMs: Long?, lastTimePosMs: Long, durationMs: Long): Boolean {
        if (durationMs <= 0L) return false
        val positionMs = timePosMs ?: lastTimePosMs.takeIf { it > 0L } ?: return false
        val gapMs = durationMs - positionMs
        return gapMs in 0L..MPV_EOF_NEAR_END_MS
    }

    /**
     * The player catalog fetch and the Details episode list are separate. Adopt
     * the Details list only when it can name a successor and the list already
     * loaded cannot — otherwise a later, richer catalog pass would be thrown away.
     */
    fun shouldAdoptSuppliedEpisodeList(
        currentVideos: List<Video>,
        suppliedVideos: List<Video>,
        currentSeason: Int?,
        currentEpisode: Int?,
        currentVideoId: String?,
    ): Boolean {
        val episode = currentEpisode ?: return false
        if (suppliedVideos.isEmpty()) return false
        if (resolveNextEpisode(currentVideos, currentSeason, episode, currentVideoId) != null) {
            return false
        }
        return resolveNextEpisode(suppliedVideos, currentSeason, episode, currentVideoId) != null
    }

    /**
     * A catalog pass that cannot name a successor must not wipe a list that can.
     * Details rows and the addon meta fetch finish in either order.
     */
    fun shouldReplaceEpisodeList(
        currentVideos: List<Video>,
        incomingVideos: List<Video>,
        currentSeason: Int?,
        currentEpisode: Int?,
        currentVideoId: String?,
    ): Boolean {
        val episode = currentEpisode ?: return true
        if (resolveNextEpisode(currentVideos, currentSeason, episode, currentVideoId) == null) {
            return true
        }
        return resolveNextEpisode(incomingVideos, currentSeason, episode, currentVideoId) != null
    }

    private fun orderedVideos(videos: List<Video>): List<Video> =
        videos
            .filter { it.episode != null }
            .sortedWith(
                compareBy<Video> { it.season ?: Int.MAX_VALUE }
                    .thenBy { it.episode ?: Int.MAX_VALUE },
            )

    private fun indexOfCurrentEpisode(
        ordered: List<Video>,
        currentSeason: Int?,
        currentEpisode: Int,
        currentVideoId: String?,
    ): Int? {
        val videoId = currentVideoId?.trim()?.takeIf { it.isNotEmpty() }
        if (videoId != null) {
            val byId = ordered.indexOfFirst { it.id == videoId }
            if (byId >= 0) return byId
        }

        if (currentSeason == null) {
            val byEpisode = ordered.indexOfFirst { it.episode == currentEpisode }
            return byEpisode.takeIf { it >= 0 }
        }

        val byMeta = ordered.indexOfFirst {
            it.season == currentSeason && it.episode == currentEpisode
        }
        if (byMeta >= 0) return byMeta

        // Player often carries season-local numbers from `:S:E` while meta.episode is absolute.
        val byIdEpisode = ordered.indexOfFirst { video ->
            val parsed = parseSeasonEpisodeFromVideoId(video.id) ?: return@indexOfFirst false
            parsed.first == currentSeason && parsed.second == currentEpisode
        }
        if (byIdEpisode >= 0) return byIdEpisode

        val seasonEps = ordered.filter { it.season == currentSeason }
        if (seasonEpisodeLooksSeriesAbsolute(seasonEps.mapNotNull { it.episode }) &&
            currentEpisode in 1..seasonEps.size
        ) {
            val target = seasonEps[currentEpisode - 1]
            return ordered.indexOfFirst { it.id == target.id }.takeIf { it >= 0 }
        }

        return null
    }

    private fun crossesUserThreshold(
        mode: NextEpisodeThresholdMode,
        percent: Float,
        minutes: Float,
        positionMs: Long,
        durationMs: Long
    ): Boolean = when (mode) {
        NextEpisodeThresholdMode.PERCENTAGE -> {
            val clamped = percent.coerceIn(MIN_THRESHOLD_PERCENT, 100f)
            (positionMs.toDouble() / durationMs.toDouble()) >= (clamped / 100.0)
        }
        NextEpisodeThresholdMode.MINUTES_BEFORE_END -> {
            val remainingMs = durationMs - positionMs
            remainingMs <= (minutes.coerceIn(0f, 3.5f) * 60_000f).toLong()
        }
    }

    /**
     * Earliest selectable percent threshold. Credits on short eps often start before 97%.
     */
    const val MIN_THRESHOLD_PERCENT = 90f

    /**
     * When IntroDB/AniSkip has no outro, open Up next at least this far from the end.
     */
    const val NO_OUTRO_REMAINING_FALLBACK_MS = 120_000L

    /** Cap for the duration-relative no-outro floor (long movies / episodes). */
    const val NO_OUTRO_REMAINING_FALLBACK_MAX_MS = 180_000L

    /** Share of runtime used for the no-outro floor (clamped to min/max above). */
    const val NO_OUTRO_REMAINING_FRACTION = 0.08

    val OUTRO_SEGMENT_TYPES = setOf("outro", "ed", "mixed-ed", "credits", "ending")

    const val POST_OUTRO_AUTOPLAY_GAP_MS = 5_000L

    const val END_OF_VIDEO_EPSILON_MS = 1_000L

    /** Positional EOF window. One MPV progress poll is [MPV_PROGRESS_POLL_MS]. */
    const val MPV_ENDED_TOLERANCE_MS = 500L

    /** Steady-state libmpv progress poll. Must match the playback sampler. */
    const val MPV_PROGRESS_POLL_MS = 1_000L

    /** A backward jump at least this large is a seek, not EOF jitter. */
    const val MPV_SEEK_BACK_RESET_MS = 5_000L

    /**
     * How far before a known duration `eof-reached` still means the file finished.
     * Container duration often outlasts the last frame by a few seconds. A dead
     * debrid link or a stale flag from the previous file is much farther away.
     */
    const val MPV_EOF_NEAR_END_MS = 15_000L

    private val SERIES_LIKE_CONTENT_TYPES = setOf(
        "series",
        "tv",
        "show",
        "shows",
        "tvshow",
        "tvshows",
        "anime",
        "episode",
        "episodes",
        "other",
    )
}
