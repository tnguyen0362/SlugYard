package com.sluggyard.tv.ui.app.streams

import android.util.Log
import com.sluggyard.tv.BuildConfig
import com.sluggyard.tv.data.remote.api.TmdbApi
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.LinkedHashMap

/**
 * Resolves whether a movie has a past digital release via TMDB (types 4–6).
 * Results are cached per IMDb / TMDB id for the process lifetime, bounded to
 * [MAX_CACHE_SIZE] LRU entries so a long-lived cached process cannot grow
 * without limit across a browsing session.
 *
 * Home TMDB rails navigate with `tmdb:{id}` — those must hit release-dates directly.
 * Requiring IMDb-only used to fail open (UNKNOWN) and let CAM junk auto-play.
 */
class DigitalReleaseLookup(
    private val tmdbApi: TmdbApi,
    private val apiKey: String = BuildConfig.TMDB_API_KEY,
) {
    private val cacheLock = Any()
    private val cache = object : LinkedHashMap<String, DigitalReleasePolicy.Status>(0, 0.75f, true) {
        override fun removeEldestEntry(
            eldest: MutableMap.MutableEntry<String, DigitalReleasePolicy.Status>?,
        ): Boolean = size > MAX_CACHE_SIZE
    }

    // TMDB original_language ("en", "ko"…), captured from the same find call the release
    // lookup already makes. Cinemeta metadata carries no language, so without this the
    // auto-picker could not tell an English film from a foreign one.
    private val languageCache = object : LinkedHashMap<String, String>(0, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, String>?): Boolean =
            size > MAX_CACHE_SIZE
    }

    private val yearCache = java.util.concurrent.ConcurrentHashMap<String, Int>()

    /** Release year seen by a previous [movieStatus] lookup for this movie; no I/O. */
    fun cachedReleaseYear(contentId: String?): Int? = cacheKey(contentId)?.let(yearCache::get)

    /** Movie status already learned for this id; no I/O. */
    fun cachedMovieStatus(contentId: String?): DigitalReleasePolicy.Status? = cacheKey(contentId)?.let(::getCached)

    private fun rememberYear(key: String, releaseDate: String?) {
        releaseDate?.take(4)?.toIntOrNull()?.let { yearCache[key] = it }
    }

    /**
     * Adds what is already known about the requested title, so a release can be checked against it:
     * the movie's year and release status, or the episode being asked for. No I/O.
     */
    internal fun describe(
        context: StreamScoringEngine.Context,
        contentId: String,
        season: Int? = null,
        episode: Int? = null,
        fallbackYear: Int? = null,
    ): StreamScoringEngine.Context {
        val fromId = cacheKey(contentId)?.let { parseEpisodeCoordinate(contentId) }
        return context.copy(
            releaseYear = context.releaseYear ?: cachedReleaseYear(contentId) ?: fallbackYear,
            language = context.language ?: cachedOriginalLanguage(contentId),
            digitalReleaseStatus = context.digitalReleaseStatus
                ?: if (fromId == null) cacheKey(contentId)?.let(::getCached) else null,
            season = fromId?.first ?: season,
            episode = fromId?.second ?: episode,
        )
    }

    /** Drops all cached rows (called on OS memory pressure; rebuilt on next lookup). */
    fun clear() = synchronized(cacheLock) {
        cache.clear()
        languageCache.clear()
        yearCache.clear()
    }

    /** Original language seen by a previous [movieStatus] lookup for this id; no I/O. */
    fun cachedOriginalLanguage(contentId: String?): String? {
        val key = cacheKey(contentId) ?: return null
        return synchronized(cacheLock) { languageCache[key] }
    }

    private fun putLanguage(key: String, language: String?) {
        val code = language?.trim()?.lowercase()?.takeIf { it.isNotEmpty() } ?: return
        synchronized(cacheLock) { languageCache[key] = code }
    }

    private fun getCached(key: String): DigitalReleasePolicy.Status? =
        synchronized(cacheLock) { cache[key] }

    private fun putCached(key: String, status: DigitalReleasePolicy.Status) =
        synchronized(cacheLock) { cache[key] = status }

    suspend fun movieStatus(contentId: String?, contentType: String?): DigitalReleasePolicy.Status =
        withContext(Dispatchers.IO) {
            val type = contentType?.trim()?.lowercase().orEmpty()
            val series = type in SERIES_TYPES
            if (type !in MOVIE_TYPES && !series) return@withContext DigitalReleasePolicy.Status.UNKNOWN
            if (apiKey.isBlank()) return@withContext DigitalReleasePolicy.Status.UNKNOWN

            val baseCacheKey = cacheKey(contentId) ?: return@withContext DigitalReleasePolicy.Status.UNKNOWN
            // Episode ids are series ids with a :season:episode suffix. Keep that
            // coordinate in the cache key; caching a show-level answer for every
            // episode is both incorrect and capable of turning a released episode
            // into a false NOT_YET result.
            val episode = parseEpisodeCoordinate(contentId)
            val cacheKey = if (series && episode != null) {
                "$baseCacheKey:s${episode.first}e${episode.second}"
            } else {
                baseCacheKey
            }
            getCached(cacheKey)?.let {
                Log.i(TAG, "cache hit key=$cacheKey status=$it type=$type")
                if (!series) ensureYear(baseCacheKey, contentId)
                return@withContext it
            }

            val status = runCatching {
                val tmdbId = parseTmdbId(contentId)
                if (tmdbId != null) {
                    lookupByTmdbId(tmdbId, series, episode)
                } else {
                    val imdb = normalizeImdbId(contentId)
                        ?: return@runCatching DigitalReleasePolicy.Status.UNKNOWN
                    lookupByImdb(imdb, series, episode)
                }
            }
                // A caller's timeout is not an answer; swallowing it cached UNKNOWN for the session.
                .onFailure { if (it is CancellationException) throw it }
                .onFailure { Log.w(TAG, "digital-release lookup failed for $cacheKey: ${it.message}") }
                .getOrDefault(DigitalReleasePolicy.Status.UNKNOWN)
            Log.i(TAG, "resolved key=$cacheKey status=$status type=$type id=$contentId")
            // UNKNOWN is usually a network failure: retry next time instead of failing open all session.
            if (status != DigitalReleasePolicy.Status.UNKNOWN) putCached(cacheKey, status)
            if (!series) ensureYear(baseCacheKey, contentId)
            status
        }

    /** IMDb lookups learn the year on the way; TMDB ids need one more call. Never fails the caller. */
    private suspend fun ensureYear(key: String, contentId: String?) {
        if (yearCache[key] != null) return
        val tmdbId = parseTmdbId(contentId) ?: return
        try {
            rememberYear(key, tmdbApi.getMovieDetails(tmdbId, apiKey).body()?.releaseDate)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            Log.w(TAG, "release year lookup failed for $key: ${failure.message}")
        }
    }

    private suspend fun lookupByImdb(
        imdbId: String,
        series: Boolean,
        episode: Pair<Int, Int>? = null,
    ): DigitalReleasePolicy.Status {
        val find = tmdbApi.findByExternalId(imdbId, apiKey)
        if (!find.isSuccessful) return DigitalReleasePolicy.Status.UNKNOWN
        // TMDB's find endpoint separates movie and TV hits; a series must resolve
        // through tv_results or the movie lookup will 404 / fail open.
        val results = if (series) find.body()?.tvResults else find.body()?.movieResults
        val hit = results?.firstOrNull() ?: return DigitalReleasePolicy.Status.UNKNOWN
        // Screens may hold either id for the same title.
        for (key in listOf(imdbId, "tmdb:${hit.id}")) {
            putLanguage(key, hit.originalLanguage)
            if (!series) rememberYear(key, hit.releaseDate)
        }
        val tmdbId = hit.id
        return lookupByTmdbId(tmdbId, series, episode)
    }

    private suspend fun lookupByTmdbId(
        tmdbId: Int,
        series: Boolean,
        episode: Pair<Int, Int>? = null,
    ): DigitalReleasePolicy.Status {
        if (!series) {
            val releases = tmdbApi.getMovieReleaseDates(tmdbId, apiKey)
            if (!releases.isSuccessful) {
                Log.w(TAG, "release-dates HTTP ${releases.code()} for tmdb:$tmdbId — trying primary release_date")
                return lookupPrimaryReleaseFallback(tmdbId)
            }
            val rows = releases.body()?.results.orEmpty()
                .flatMap { country -> country.releaseDates.orEmpty() }
                .mapNotNull { item ->
                    val releaseType = item.type ?: return@mapNotNull null
                    val date = DigitalReleasePolicy.parseReleaseDate(item.releaseDate) ?: return@mapNotNull null
                    DigitalReleasePolicy.ReleaseRow(type = releaseType, date = date)
                }
            val fromRows = DigitalReleasePolicy.status(rows)
            if (fromRows != DigitalReleasePolicy.Status.UNKNOWN) {
                Log.i(TAG, "tmdb:$tmdbId status=$fromRows rows=${rows.size}")
                return fromRows
            }
            // Empty release-dates payload: fall back to movie details primary release_date so
            // theatrical-only titles (Brand New Day, etc.) are NOT_YET instead of fail-open.
            val fallback = lookupPrimaryReleaseFallback(tmdbId)
            Log.i(TAG, "tmdb:$tmdbId release-dates empty → primary fallback status=$fallback")
            return fallback
        }
        return lookupSeriesStatus(tmdbId, episode)
    }

    /**
     * Series gate: TMDB's TV status + first_air_date. Planned / in-production /
     * post-production titles are NOT_YET even without a date (the pilot has not
     * screened); otherwise a past first air is AVAILABLE and a future one NOT_YET.
     * No usable signal stays UNKNOWN (fail open).
     */
    private suspend fun lookupSeriesStatus(
        tmdbId: Int,
        episode: Pair<Int, Int>? = null,
    ): DigitalReleasePolicy.Status {
        // A TV show's first_air_date is not the release date of the selected
        // episode. Resolve the season once and use the episode air_date when the
        // playback id carries an episode coordinate. If TMDB cannot provide that
        // row, fail open rather than blocking playback on stale show metadata.
        if (episode != null) {
            val season = tmdbApi.getTvSeasonDetails(tmdbId, episode.first, apiKey)
            if (!season.isSuccessful) {
                Log.w(TAG, "episode details HTTP ${season.code()} for tmdb:$tmdbId S${episode.first}E${episode.second} — fail-open UNKNOWN")
                return DigitalReleasePolicy.Status.UNKNOWN
            }
            val airDate = season.body()?.episodes.orEmpty()
                .firstOrNull { it.episodeNumber == episode.second }
                ?.airDate
            return DigitalReleasePolicy.episodeStatus(airDate).also {
                Log.i(TAG, "tmdb:$tmdbId S${episode.first}E${episode.second} airDate='$airDate' → $it")
            }
        }
        val details = tmdbApi.getTvDetails(tmdbId, apiKey)
        if (!details.isSuccessful) {
            Log.w(TAG, "series details HTTP ${details.code()} for tmdb:$tmdbId — fail-open UNKNOWN")
            return DigitalReleasePolicy.Status.UNKNOWN
        }
        val body = details.body()
        val status = DigitalReleasePolicy.seriesStatus(body?.status, body?.firstAirDate)
        Log.i(TAG, "tmdb:$tmdbId series status='${body?.status}' firstAir='${body?.firstAirDate}' → $status")
        return status
    }

    private suspend fun lookupPrimaryReleaseFallback(tmdbId: Int): DigitalReleasePolicy.Status {
        val details = tmdbApi.getMovieDetails(tmdbId, apiKey)
        if (!details.isSuccessful) return DigitalReleasePolicy.Status.UNKNOWN
        val primary = DigitalReleasePolicy.parseReleaseDate(details.body()?.releaseDate)
        return DigitalReleasePolicy.statusFromPrimaryReleaseDate(primary)
    }

    companion object {
        /** Bounds the in-memory LRU so a long-lived cached process cannot grow without limit. */
        private const val MAX_CACHE_SIZE = 512

        private const val TAG = "DigitalRelease"
        private val MOVIE_TYPES = setOf("movie", "movies", "film", "films")
        private val SERIES_TYPES = setOf("series", "tv", "show", "shows", "tvseries", "tvshow", "episode", "episodes")

        fun cacheKey(raw: String?): String? {
            parseTmdbId(raw)?.let { return "tmdb:$it" }
            return normalizeImdbId(raw)
        }

        fun parseTmdbId(raw: String?): Int? {
            val value = raw?.trim().orEmpty()
            if (value.isBlank()) return null
            if (!value.startsWith("tmdb:", ignoreCase = true)) return null
            return value.removePrefix("tmdb:")
                .removePrefix("TMDB:")
                .substringBefore(':')
                .substringBefore('/')
                .toIntOrNull()
                ?.takeIf { it > 0 }
        }

        fun normalizeImdbId(raw: String?): String? {
            val value = raw?.trim().orEmpty()
            if (value.isBlank()) return null
            val base = value.substringBefore(':').substringBefore('/').trim()
            return base.takeIf { it.startsWith("tt", ignoreCase = true) && it.length > 2 }
                ?.lowercase()
        }

        /** Returns the 1-based season/episode suffix from IMDb or TMDB ids. */
        fun parseEpisodeCoordinate(raw: String?): Pair<Int, Int>? {
            val value = raw?.trim().orEmpty()
            if (value.isBlank()) return null
            val parts = value.split(':', limit = 4)
            val offset = if (parts.firstOrNull().equals("tmdb", ignoreCase = true)) 2 else 1
            if (parts.size < offset + 2) return null
            val season = parts[offset].toIntOrNull()?.takeIf { it >= 0 } ?: return null
            val episode = parts[offset + 1].toIntOrNull()?.takeIf { it >= 0 } ?: return null
            return season to episode
        }
    }
}
