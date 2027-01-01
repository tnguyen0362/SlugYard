package com.sluggyard.tv.core.watchstate

/**
 * Stremio-style ids often encode the episode as `showId:season:episode`
 * (`tt123:2:9`, `kitsu:45823:1:12`). Watched / progress stores must key the
 * **show** so Details `completedEpisodeKeys(metadata.id)` can find them.
 */
fun seriesContentId(contentId: String): String {
    val trimmed = contentId.trim()
    if (trimmed.isEmpty()) return trimmed
    val parts = trimmed.split(':')
    if (parts.size < 3) return trimmed
    if (isAnimeShowEpisodeId(parts)) return parts.dropLast(1).joinToString(":")
    val season = parts[parts.lastIndex - 1].toIntOrNull() ?: return trimmed
    val episode = parts.last().toIntOrNull() ?: return trimmed
    if (season < 0 || episode <= 0) return trimmed
    return parts.dropLast(2).joinToString(":")
}

private val ANIME_ID_PREFIXES = setOf("kitsu", "mal", "anilist", "anidb")

/** `kitsu:12345:7` is show 12345, episode 7. These catalogs give every season its own show id. */
private fun isAnimeShowEpisodeId(parts: List<String>): Boolean =
    parts.size == 3 && parts[0].lowercase() in ANIME_ID_PREFIXES

/** Trailing `:season:episode` from Stremio-style video ids. */
fun parseSeasonEpisodeFromVideoId(videoId: String): Pair<Int, Int>? {
    val parts = videoId.trim().split(':')
    if (parts.size < 3 || isAnimeShowEpisodeId(parts)) return null
    val season = parts[parts.lastIndex - 1].toIntOrNull() ?: return null
    val episode = parts.last().toIntOrNull() ?: return null
    if (season < 0 || episode <= 0) return null
    return season to episode
}

/**
 * True when episode numbers in a season look like continuous series-wide counters
 * (e.g. S2 is 13..24) rather than season-local (1..N).
 */
fun seasonEpisodeLooksSeriesAbsolute(episodeNumbers: List<Int>): Boolean {
    // Need at least two numbers to tell absolute (13..24) from season-local (1..N).
    // A lone ep>1 must not renumber to 1 (e.g. sparse S2E2-only lists).
    if (episodeNumbers.size < 2) return false
    val min = episodeNumbers.min()
    val max = episodeNumbers.max()
    // Season-local packs usually start near 1; continuous packs jump high (S1 max + 1).
    // A list that merely lacks its first episode or two (2, 3, 4) is still season-local.
    return min > 3 && max > episodeNumbers.size
}

/**
 * Season-local (season, episode) pairs in watch order. Some catalogs count episodes across the
 * whole show, so season 2 reads 13..24; watch history and sources always use 1..12. Comparing the
 * two advanced "next up" to the wrong episode.
 */
fun seasonLocalEpisodeOrder(episodes: Collection<Pair<Int, Int>>): List<Pair<Int, Int>> =
    episodes
        .groupBy({ it.first }, { it.second })
        .toSortedMap()
        .flatMap { (season, numbers) ->
            val sorted = numbers.distinct().sorted()
            val offset = if (season > 0 && seasonEpisodeLooksSeriesAbsolute(sorted)) sorted.first() - 1 else 0
            sorted.map { season to it - offset }
        }

/**
 * The id sources expect for one episode: `tt123:2:9`, or `kitsu:123:9` for anime catalogs, which
 * have no seasons. Ids that already name an episode are left alone.
 */
fun episodeStreamId(id: String, season: Int?, episode: Int?): String {
    if (season == null || episode == null) return id
    val parts = id.split(':')
    if (parts.size == 2 && parts[0].lowercase() in ANIME_ID_PREFIXES) return "$id:$episode"
    val isShowId = (id.startsWith("tt") && ':' !in id) ||
        (id.startsWith("tmdb:", ignoreCase = true) && id.count { it == ':' } == 1)
    return if (isShowId) "$id:$season:$episode" else id
}

/**
 * Season-local number for UI badges / TorBox-facing SxEy.
 * Prefer video-id `:season:episode`, then index renumber when meta is absolute, else meta.
 */
fun seasonLocalDisplayNumber(
    videoId: String,
    season: Int,
    metaEpisode: Int,
    seasonIndex0: Int,
    looksSeriesAbsolute: Boolean,
): Int {
    val fromId = parseSeasonEpisodeFromVideoId(videoId)
    if (fromId != null && fromId.first == season && fromId.second > 0) {
        return fromId.second
    }
    if (looksSeriesAbsolute) return seasonIndex0 + 1
    return metaEpisode.takeIf { it > 0 } ?: (seasonIndex0 + 1)
}
