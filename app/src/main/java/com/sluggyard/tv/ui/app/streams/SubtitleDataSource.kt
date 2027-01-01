package com.sluggyard.tv.ui.app.streams

import com.sluggyard.tv.core.addonprotocol.AddonRegistryState
import com.sluggyard.tv.core.addonprotocol.AddonResource
import com.sluggyard.tv.core.addonprotocol.AddonSubtitleTrack
import com.sluggyard.tv.core.addonprotocol.AddonTransportResult
import com.sluggyard.tv.core.addonprotocol.ManagedAddon
import com.sluggyard.tv.core.addonprotocol.StremioAddonGateway
import com.sluggyard.tv.core.addonprotocol.StremioResponseDecoder
import com.sluggyard.tv.core.aggregation.AddonFanoutResult
import com.sluggyard.tv.core.aggregation.AddonFanoutTask
import com.sluggyard.tv.core.aggregation.DEFAULT_ADDON_CONCURRENCY
import com.sluggyard.tv.core.aggregation.boundedAddonFanout
import com.sluggyard.tv.ui.app.isSeriesType
import com.sluggyard.tv.ui.screens.player.PlayerSubtitleUtils
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.flow

sealed interface SubtitleGroupState {
    data object Loading : SubtitleGroupState
    data object Empty : SubtitleGroupState
    data class Content(val tracks: List<AddonSubtitleTrack>) : SubtitleGroupState
    data class Error(val message: String) : SubtitleGroupState
}

data class SubtitleGroup(
    val addonId: String,
    val addonName: String,
    val state: SubtitleGroupState,
)

/** Loads subtitles independently; consumers may start collecting it before or after stream groups. */
class SubtitleDataSource(
    private val registrySnapshot: suspend () -> AddonRegistryState,
    private val gateway: StremioAddonGateway,
) {
    companion object {
        /** Per-addon result ceiling after language + format ranking. */
        private const val MAX_SUBTITLES_PER_ADDON = 100
    }

    fun subtitleGroups(
        type: String,
        id: String,
        langs: List<String>? = null,
        maxConcurrent: Int = DEFAULT_ADDON_CONCURRENCY,
        video: SubtitleVideoInfo? = null,
    ): Flow<List<SubtitleGroup>> = flow {
        val extras = video?.toExtras().orEmpty()
        val addons = registrySnapshot().enabledAddons.filter { AddonResource.SUBTITLES in it.manifest.resources }
        val groups = addons.map { addon ->
            SubtitleGroup(addon.manifest.id, addon.manifest.name, SubtitleGroupState.Loading)
        }.toMutableList()
        emit(groups.toList())
        val addonsById = addons.associateBy { it.manifest.id }
        val tasks = addons.map { addon ->
            AddonFanoutTask(addon.manifest.id) {
                when (val response = gateway.fetchSubtitles(
                    addon.configuredManifestUrl ?: addon.manifestUrl,
                    type,
                    id,
                    langs?.joinToString(","),
                    extras,
                )) {
                    is AddonTransportResult.Success -> StremioResponseDecoder.subtitles(response.value)
                    else -> throw SubtitleLoadException(addon, response)
                }
            }
        }
        boundedAddonFanout(tasks, maxConcurrent).collect { result ->
            val addon = addonsById[result.key] ?: return@collect
            val index = groups.indexOfFirst { it.addonId == addon.manifest.id }
            if (index < 0) return@collect
            val state = when (result) {
                is AddonFanoutResult.Success -> if (result.value.isEmpty()) {
                    SubtitleGroupState.Empty
                } else {
                    SubtitleGroupState.Content(rankSubtitles(result.value, langs, video?.filename).take(MAX_SUBTITLES_PER_ADDON))
                }
                is AddonFanoutResult.Failure -> SubtitleGroupState.Error("This addon could not load subtitles")
            }
            groups[index] = groups[index].copy(state = state)
            emit(groups.toList())
        }
    }
}

/**
 * Belts-and-braces language filter for addons that ignore the langs query, then
 * best-quality-first ordering (ASS > SRT > VTT > other) so the per-addon cap
 * keeps the useful rows.
 */
internal fun rankSubtitles(
    tracks: List<AddonSubtitleTrack>,
    langs: List<String>?,
    playingFile: String? = null,
): List<AddonSubtitleTrack> {
    val targets = langs?.map { it.trim().lowercase() }?.toSet().orEmpty()
    val filtered = if (targets.isEmpty()) {
        tracks
    } else {
        // Addons answer with ISO 639-2 ("eng", "spa") while the preference is ISO 639-1 ("en"),
        // so a literal compare dropped every row and "scoped" search was always empty.
        tracks.filter { track -> targets.any { PlayerSubtitleUtils.matchesLanguageCode(track.language, it) } }
    }
    val playing = playingFile?.let(::releaseTokens).orEmpty()
    return filtered.sortedWith(
        compareByDescending<AddonSubtitleTrack> { it.madeForThisFile }
            .thenByDescending { releaseCloseness(it.releaseName, playing) }
            .thenByDescending { formatPriority(it.format) },
    )
}

/**
 * How likely a subtitle timed for [releaseName] also fits the playing file. Cuts of a show differ by
 * who published it, so the service and the group say more than anything else in the name.
 */
internal fun releaseCloseness(releaseName: String?, playing: Set<String>): Int {
    if (releaseName == null || playing.isEmpty()) return 0
    return releaseTokens(releaseName).intersect(playing).sumOf { token ->
        when (token) {
            in STREAMING_SERVICES -> 20
            in SOURCE_KINDS -> 10
            in COMMON_TAGS -> 1
            else -> 0
        }
    } + if (releaseGroup(releaseName)?.let { it in playing } == true) 40 else 0
}

internal fun releaseTokens(name: String): Set<String> =
    name.lowercase().replace("web-dl", "webdl").replace("blu-ray", "bluray").split(Regex("[^a-z0-9]+")).filter { it.isNotEmpty() }.toSet()

private fun releaseGroup(name: String): String? =
    name.trim().substringAfterLast('-', "").lowercase().split(Regex("[^a-z0-9]+")).firstOrNull { it.length > 2 }

private val STREAMING_SERVICES =
    setOf("nf", "amzn", "dsnp", "viu", "viki", "tving", "iq", "wavve", "kcw", "hulu", "max", "hmax", "atvp", "pcok", "pmtp", "cr", "friday")
private val SOURCE_KINDS = setOf("webdl", "webrip", "bluray", "remux", "hdtv", "dvdrip")
private val COMMON_TAGS = setOf("1080p", "2160p", "720p", "extended", "uncut")

private fun formatPriority(format: String?): Int = when (format?.trim()?.lowercase()) {
    "ass", "ssa" -> 5
    "srt", "subrip" -> 4
    "vtt", "webvtt" -> 3
    "mks" -> 2
    "pgs" -> 0
    else -> 1
}

/** Identity of the file being played, so subtitle addons can match this exact release. */
data class SubtitleVideoInfo(
    val hash: String? = null,
    val sizeBytes: Long? = null,
    val filename: String? = null,
) {
    fun toExtras(): Map<String, String> = buildMap {
        hash?.takeIf { it.isNotBlank() }?.let { put("videoHash", it) }
        sizeBytes?.takeIf { it > 0L }?.let { put("videoSize", it.toString()) }
        filename?.takeIf { it.isNotBlank() }?.let { put("filename", it) }
    }
}

/** Stremio subtitle addons (OpenSubtitles v3) expect `{imdb}:{season}:{episode}` for series. */
internal fun stremioSubtitleLookupId(
    contentType: String,
    contentId: String,
    season: Int?,
    episode: Int?,
): String {
    if (contentId.contains(':')) return contentId
    if (isSeriesType(contentType) && season != null && episode != null) {
        return "$contentId:$season:$episode"
    }
    return contentId
}

private class SubtitleLoadException(
    addon: ManagedAddon,
    result: AddonTransportResult<*>,
) : RuntimeException("${addon.manifest.name} subtitle request failed: ${result::class.simpleName}")
