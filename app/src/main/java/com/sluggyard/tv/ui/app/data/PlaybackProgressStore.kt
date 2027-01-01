package com.sluggyard.tv.ui.app.data

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import com.sluggyard.tv.data.repository.StreamMergeUtils
import com.sluggyard.tv.core.sync.ProgressSyncBridge
import com.sluggyard.tv.core.sync.model.CloudWatchProgress
import com.sluggyard.tv.core.watchstate.WatchStatePolicy
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * Rewrite-owned playback checkpoints. This deliberately stores only presentation-neutral state;
 * the retained player remains the source of decoder and playback-engine behavior.
 */
data class PlaybackCheckpoint(
    val contentId: String,
    val contentType: String,
    val title: String,
    val posterUrl: String? = null,
    val addonId: String? = null,
    val parentId: String? = null,
    val parentType: String? = null,
    val positionMs: Long,
    val durationMs: Long,
    val updatedAtEpochMs: Long,
    val season: Int? = null,
    val episode: Int? = null,
    val contentGenres: String? = null,
    val contentLanguage: String? = null,
    /**
     * Explicit 0..1 progress for Trakt (and similar) entries that only have a percent.
     * Not persisted — display-only for Home Continue Watching.
     */
    val remoteProgressFraction: Double? = null,
) {
    val progressFraction: Double?
        get() = remoteProgressFraction?.coerceIn(0.0, 1.0)
            ?: durationMs.takeIf { it > 0 }?.let { positionMs.toDouble() / it }

    /** Continue Watching membership: percentage threshold or the absolute ~10s floor. */
    val isResumable: Boolean
        get() = remoteProgressFraction?.let {
            it >= com.sluggyard.tv.core.watchstate.STARTED_PROGRESS_FRACTION &&
                !WatchStatePolicy.isCompleted(it, durationMs)
        }
            ?: WatchStatePolicy.isStartedButIncomplete(positionMs, durationMs)
}

/** Keep one Continue Watching tile per series while retaining the newest episode checkpoint. */
internal fun groupPlaybackCheckpoints(
    checkpoints: List<PlaybackCheckpoint>,
): List<PlaybackCheckpoint> = checkpoints
    .groupBy { checkpoint ->
        val isEpisode = checkpoint.season != null ||
            checkpoint.episode != null ||
            checkpoint.parentType.equals("series", ignoreCase = true)
        if (!isEpisode) {
            checkpoint.contentId
        } else {
            checkpoint.parentId?.takeIf { it.isNotBlank() }
                ?: StreamMergeUtils.deriveInlineMetaId(checkpoint.contentId)
        }
    }
    .values
    .mapNotNull { group ->
        group.maxWithOrNull(
            compareBy<PlaybackCheckpoint> { it.updatedAtEpochMs }
                .thenBy { it.season ?: -1 }
                .thenBy { it.episode ?: -1 }
                .thenBy { it.contentId },
        )
    }
    .sortedByDescending(PlaybackCheckpoint::updatedAtEpochMs)

/**
 * Last episode that hit the 98% completion threshold for a series. Used so Continue Watching
 * can advance to Next Up even when Watched-items / Trakt seeds are empty or lag.
 */
data class SeriesCompletionSeed(
    val seriesKey: String,
    val showId: String,
    val season: Int,
    val episode: Int,
    val title: String,
    val posterUrl: String? = null,
    val addonId: String? = null,
    val watchedAtMs: Long,
    val contentGenres: String? = null,
    val contentLanguage: String? = null,
)

interface PlaybackProgressRepository {
    val checkpoints: Flow<List<PlaybackCheckpoint>>
    /** One row per series show id — newest completed episode seed. */
    val seriesCompletionSeeds: Flow<List<SeriesCompletionSeed>>
    suspend fun save(checkpoint: PlaybackCheckpoint)
    suspend fun remove(contentId: String, season: Int? = null, episode: Int? = null)
}

private fun playbackProgressKey(profileId: String) = stringPreferencesKey("app_playback_progress_v2_$profileId")
private fun seriesCompletionSeedsKey(profileId: String) =
    stringPreferencesKey("app_playback_completion_seeds_v1_$profileId")
private const val MAX_STORED_CHECKPOINTS = 100
private const val MAX_STORED_COMPLETION_SEEDS = 40

class PlaybackProgressStore(
    private val dataStore: DataStore<Preferences>,
    private val profiles: ProfileRepository = DefaultPlaybackProfileRepository,
    private val syncBridge: ProgressSyncBridge? = null,
) : PlaybackProgressRepository {
    override val checkpoints: Flow<List<PlaybackCheckpoint>> = combine(dataStore.data, profiles.state) { preferences, profileState ->
        preferences[playbackProgressKey(profileState.activeProfile.id)]
            ?.let(PlaybackProgressCodec::decode)
            .orEmpty()
            .asSequence()
            .filter(PlaybackCheckpoint::isResumable)
            .distinctBy { progressKey(it.contentId, it.season, it.episode) }
            .sortedByDescending(PlaybackCheckpoint::updatedAtEpochMs)
            .toList()
    }

    override val seriesCompletionSeeds: Flow<List<SeriesCompletionSeed>> =
        combine(dataStore.data, profiles.state) { preferences, profileState ->
            preferences[seriesCompletionSeedsKey(profileState.activeProfile.id)]
                ?.let(SeriesCompletionSeedCodec::decode)
                .orEmpty()
                .sortedByDescending(SeriesCompletionSeed::watchedAtMs)
        }

    override suspend fun save(checkpoint: PlaybackCheckpoint) {
        if (!checkpoint.isPersistable()) return
        val profileId = profiles.state.first().activeProfile.id
        dataStore.edit { preferences ->
            val key = playbackProgressKey(profileId)
            val existing = preferences[key]
                ?.let(PlaybackProgressCodec::decode)
                .orEmpty()
                .associateBy { progressKey(it.contentId, it.season, it.episode) }
                .toMutableMap()
            val checkpointKey = progressKey(checkpoint.contentId, checkpoint.season, checkpoint.episode)
            when {
                checkpoint.isResumable -> existing[checkpointKey] = checkpoint
                // Completing (see WatchStatePolicy) clears resume for that episode and records a next-up seed.
                // Sub-threshold exits must NOT wipe a longer resume.
                WatchStatePolicy.isCompleted(checkpoint.progressFraction, checkpoint.durationMs) -> {
                    existing.remove(checkpointKey)
                    rememberSeriesCompletionSeed(preferences, profileId, checkpoint)
                }
                else -> Unit
            }
            val retained = existing.values
                .asSequence()
                .filter(PlaybackCheckpoint::isPersistable)
                .sortedByDescending(PlaybackCheckpoint::updatedAtEpochMs)
                .take(MAX_STORED_CHECKPOINTS)
                .toList()
            preferences[key] = PlaybackProgressCodec.encode(retained)
        }
        val numericProfileId = cloudLinkedProfileIdOrNull(profileId) ?: return
        when {
            checkpoint.isResumable ->
                syncBridge?.record(checkpoint.toCloudProgress(numericProfileId))
            WatchStatePolicy.isCompleted(checkpoint.progressFraction, checkpoint.durationMs) ->
                syncBridge?.remove(
                    profileId = numericProfileId,
                    progressKey = progressKey(checkpoint.contentId, checkpoint.season, checkpoint.episode),
                    changedAtEpochMs = checkpoint.updatedAtEpochMs,
                )
            else -> Unit
        }
    }

    override suspend fun remove(contentId: String, season: Int?, episode: Int?) {
        val profileId = profiles.state.first().activeProfile.id
        dataStore.edit { preferences ->
            val key = playbackProgressKey(profileId)
            val remaining = preferences[key]
                ?.let(PlaybackProgressCodec::decode)
                .orEmpty()
                .filterNot {
                    it.contentId == contentId &&
                        (season == null || it.season == season) &&
                        (episode == null || it.episode == episode)
                }
            preferences[key] = PlaybackProgressCodec.encode(remaining)
            // User-driven remove from CW: also drop completion seed for that show so Next Up goes away.
            if (season == null && episode == null) {
                val showId = StreamMergeUtils.deriveInlineMetaId(contentId)
                val seedsKey = seriesCompletionSeedsKey(profileId)
                val seeds = preferences[seedsKey]
                    ?.let(SeriesCompletionSeedCodec::decode)
                    .orEmpty()
                    .filterNot { it.seriesKey == showId || it.showId == showId || it.seriesKey == contentId }
                preferences[seedsKey] = SeriesCompletionSeedCodec.encode(seeds)
            }
        }
        syncBridge?.remove(
            profileId = cloudLinkedProfileIdOrNull(profileId) ?: return,
            progressKey = progressKey(contentId, season, episode),
            changedAtEpochMs = System.currentTimeMillis(),
        )
    }

    private fun rememberSeriesCompletionSeed(
        preferences: androidx.datastore.preferences.core.MutablePreferences,
        profileId: String,
        checkpoint: PlaybackCheckpoint,
    ) {
        val season = checkpoint.season ?: return
        val episode = checkpoint.episode ?: return
        if (season <= 0 || episode <= 0) return
        val isSeries = checkpoint.parentType.equals("series", ignoreCase = true) ||
            checkpoint.contentType.equals("series", ignoreCase = true) ||
            checkpoint.contentType.equals("tv", ignoreCase = true) ||
            checkpoint.contentType.equals("show", ignoreCase = true) ||
            checkpoint.season != null
        if (!isSeries) return
        val showId = checkpoint.parentId?.takeIf { it.isNotBlank() }
            ?: StreamMergeUtils.deriveInlineMetaId(checkpoint.contentId)
        if (showId.isBlank()) return
        val seed = SeriesCompletionSeed(
            seriesKey = showId,
            showId = showId,
            season = season,
            episode = episode,
            title = checkpoint.title,
            posterUrl = checkpoint.posterUrl,
            addonId = checkpoint.addonId,
            watchedAtMs = checkpoint.updatedAtEpochMs,
            contentGenres = checkpoint.contentGenres,
            contentLanguage = checkpoint.contentLanguage,
        )
        val seedsKey = seriesCompletionSeedsKey(profileId)
        val byKey = (preferences[seedsKey]?.let(SeriesCompletionSeedCodec::decode).orEmpty())
            .associateBy(SeriesCompletionSeed::seriesKey)
            .toMutableMap()
        val existing = byKey[showId]
        // Prefer the furthest SxE; tie-break by most recent watch.
        val keep = when {
            existing == null -> seed
            existing.season > seed.season ||
                (existing.season == seed.season && existing.episode > seed.episode) -> existing
            else -> seed
        }
        byKey[showId] = keep
        preferences[seedsKey] = SeriesCompletionSeedCodec.encode(
            byKey.values
                .sortedByDescending(SeriesCompletionSeed::watchedAtMs)
                .take(MAX_STORED_COMPLETION_SEEDS),
        )
    }
}

private object DefaultPlaybackProfileRepository : ProfileRepository {
    override val state = flowOf(ProfileState())
    override suspend fun select(profileId: String) = Unit
    override suspend fun create(name: String) = Profile(ProfileState.DefaultProfileId, "Viewer")
    override suspend fun rename(profileId: String, name: String) = Unit
    override suspend fun remove(profileId: String) = Unit
    override suspend fun setRememberLastProfile(enabled: Boolean) = Unit
    override suspend fun migrateIfDefault(profiles: List<PriorProfileSnapshot>, activeProfileId: String, rememberLastProfile: Boolean) = Unit
}

object PlaybackProgressCodec {
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    fun encode(checkpoints: List<PlaybackCheckpoint>): String = json.encodeToString(
        StoredPlaybackCheckpoints(checkpoints.map(StoredPlaybackCheckpoint::from)),
    )

    fun decode(raw: String): List<PlaybackCheckpoint> = decodeOrNull(raw).orEmpty()
    fun decodeOrNull(raw: String): List<PlaybackCheckpoint>? = runCatching {
        json.decodeFromString<StoredPlaybackCheckpoints>(raw).items
            .asSequence()
            .map(StoredPlaybackCheckpoint::toModel)
            .filter(PlaybackCheckpoint::isPersistable)
            .sortedByDescending(PlaybackCheckpoint::updatedAtEpochMs)
            .take(MAX_STORED_CHECKPOINTS)
            .toList()
    }.getOrNull()
}

object SeriesCompletionSeedCodec {
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    fun encode(seeds: List<SeriesCompletionSeed>): String =
        json.encodeToString(StoredSeriesCompletionSeeds(seeds.map(StoredSeriesCompletionSeed::from)))

    fun decode(raw: String): List<SeriesCompletionSeed> = runCatching {
        json.decodeFromString<StoredSeriesCompletionSeeds>(raw).items.map(StoredSeriesCompletionSeed::toModel)
    }.getOrDefault(emptyList())
}

private fun PlaybackCheckpoint.isPersistable(): Boolean =
    contentId.isNotBlank() &&
        contentType.isNotBlank() &&
        title.isNotBlank() &&
        positionMs >= 0L &&
        durationMs > 0L &&
        updatedAtEpochMs >= 0L

private fun PlaybackCheckpoint.toCloudProgress(profileId: Int) = CloudWatchProgress(
    profileId = profileId,
    progressKey = progressKey(contentId, season, episode),
    contentId = contentId,
    contentType = contentType,
    videoId = contentId,
    season = season,
    episode = episode,
    position = positionMs,
    duration = durationMs,
    lastWatched = updatedAtEpochMs,
    changedAt = updatedAtEpochMs,
)

@Serializable
private data class StoredPlaybackCheckpoints(val items: List<StoredPlaybackCheckpoint> = emptyList())

@Serializable
private data class StoredPlaybackCheckpoint(
    val contentId: String,
    val contentType: String,
    val title: String,
    val posterUrl: String? = null,
    val addonId: String? = null,
    val parentId: String? = null,
    val parentType: String? = null,
    val positionMs: Long,
    val durationMs: Long,
    val updatedAtEpochMs: Long,
    val season: Int? = null,
    val episode: Int? = null,
    val contentGenres: String? = null,
    val contentLanguage: String? = null,
) {
    fun toModel() = PlaybackCheckpoint(
        contentId = contentId,
        contentType = contentType,
        title = title,
        posterUrl = posterUrl,
        addonId = addonId,
        parentId = parentId,
        parentType = parentType,
        positionMs = positionMs,
        durationMs = durationMs,
        updatedAtEpochMs = updatedAtEpochMs,
        season = season,
        episode = episode,
        contentGenres = contentGenres,
        contentLanguage = contentLanguage,
    )

    companion object {
        fun from(model: PlaybackCheckpoint) = StoredPlaybackCheckpoint(
            contentId = model.contentId,
            contentType = model.contentType,
            title = model.title,
            posterUrl = model.posterUrl,
            addonId = model.addonId,
            parentId = model.parentId,
            parentType = model.parentType,
            positionMs = model.positionMs,
            durationMs = model.durationMs,
            updatedAtEpochMs = model.updatedAtEpochMs,
            season = model.season,
            episode = model.episode,
            contentGenres = model.contentGenres,
            contentLanguage = model.contentLanguage,
        )
    }
}

@Serializable
private data class StoredSeriesCompletionSeeds(val items: List<StoredSeriesCompletionSeed> = emptyList())

@Serializable
private data class StoredSeriesCompletionSeed(
    val seriesKey: String,
    val showId: String,
    val season: Int,
    val episode: Int,
    val title: String,
    val posterUrl: String? = null,
    val addonId: String? = null,
    val watchedAtMs: Long,
    val contentGenres: String? = null,
    val contentLanguage: String? = null,
) {
    fun toModel() = SeriesCompletionSeed(
        seriesKey = seriesKey,
        showId = showId,
        season = season,
        episode = episode,
        title = title,
        posterUrl = posterUrl,
        addonId = addonId,
        watchedAtMs = watchedAtMs,
        contentGenres = contentGenres,
        contentLanguage = contentLanguage,
    )

    companion object {
        fun from(model: SeriesCompletionSeed) = StoredSeriesCompletionSeed(
            seriesKey = model.seriesKey,
            showId = model.showId,
            season = model.season,
            episode = model.episode,
            title = model.title,
            posterUrl = model.posterUrl,
            addonId = model.addonId,
            watchedAtMs = model.watchedAtMs,
            contentGenres = model.contentGenres,
            contentLanguage = model.contentLanguage,
        )
    }
}
