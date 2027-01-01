package com.sluggyard.tv.data.remote.api

import com.squareup.moshi.Json
import com.squareup.moshi.JsonClass
import retrofit2.Response
import retrofit2.http.Body
import retrofit2.http.GET
import retrofit2.http.Header
import retrofit2.http.POST
import retrofit2.http.Path
import retrofit2.http.Query

// --- IntroDB API ---

interface IntroDbApi {
    @GET("segments")
    suspend fun getSegments(
        @Query("imdb_id") imdbId: String,
        @Query("season") season: Int,
        @Query("episode") episode: Int
    ): Response<IntroDbSegmentsResponse>
}

@JsonClass(generateAdapter = true)
data class IntroDbSegmentsResponse(
    @Json(name = "imdb_id") val imdbId: String? = null,
    @Json(name = "season") val season: Int? = null,
    @Json(name = "episode") val episode: Int? = null,
    @Json(name = "intro") val intro: IntroDbSegment? = null,
    @Json(name = "recap") val recap: IntroDbSegment? = null,
    @Json(name = "outro") val outro: IntroDbSegment? = null
)

@JsonClass(generateAdapter = true)
data class IntroDbSegment(
    @Json(name = "start_sec") val startSec: Double? = null,
    @Json(name = "end_sec") val endSec: Double? = null,
    @Json(name = "start_ms") val startMs: Long? = null,
    @Json(name = "end_ms") val endMs: Long? = null,
    @Json(name = "confidence") val confidence: Double? = null,
    @Json(name = "submission_count") val submissionCount: Int? = null,
    @Json(name = "updated_at") val updatedAt: String? = null
)

// --- TheIntroDB API ---

interface TheIntroDbApi {
    @GET("v2/media")
    suspend fun getMedia(
        @Query("imdb_id") imdbId: String,
        @Query("season") season: Int,
        @Query("episode") episode: Int
    ): Response<TheIntroDbResponse>
}

@JsonClass(generateAdapter = true)
data class TheIntroDbResponse(
    @Json(name = "intro") val intro: List<TheIntroDbSegment>? = null,
    @Json(name = "recap") val recap: List<TheIntroDbSegment>? = null,
    @Json(name = "credits") val credits: List<TheIntroDbSegment>? = null
)

/** A missing start means the beginning of the file, a missing end its last second. */
@JsonClass(generateAdapter = true)
data class TheIntroDbSegment(
    @Json(name = "start_ms") val startMs: Long? = null,
    @Json(name = "end_ms") val endMs: Long? = null
)

// --- AniSkip API ---

interface AniSkipApi {
    @GET("skip-times/{malId}/{episode}")
    suspend fun getSkipTimes(
        @Path("malId") malId: String,
        @Path("episode") episode: Int,
        @Query("types[]") types: List<String>,
        @Query("episodeLength") episodeLength: Int = 0
    ): Response<AniSkipResponse>
}

@JsonClass(generateAdapter = true)
data class AniSkipResponse(
    @Json(name = "found") val found: Boolean = false,
    @Json(name = "results") val results: List<AniSkipResult>? = null
)

@JsonClass(generateAdapter = true)
data class AniSkipResult(
    @Json(name = "interval") val interval: AniSkipInterval,
    @Json(name = "skipType") val skipType: String,
    @Json(name = "skipId") val skipId: String? = null
)

@JsonClass(generateAdapter = true)
data class AniSkipInterval(
    @Json(name = "startTime") val startTime: Double,
    @Json(name = "endTime") val endTime: Double
)

// --- ARM API (IMDB -> MAL ID resolution) ---

interface ArmApi {
    // /imdb?id=...&include=myanimelist,anilist,kitsu  → List<ArmEntry> (one per season)
    @GET("imdb")
    suspend fun resolveImdbToAll(
        @Query("id") imdbId: String,
        @Query("include") include: String = "myanimelist,anilist,kitsu"
    ): Response<List<ArmEntry>>

    // /ids?source=myanimelist&id=...&include=anilist  → single ArmEntry
    @GET("ids")
    suspend fun resolveMalToAnilist(
        @Query("source") source: String = "myanimelist",
        @Query("id") malId: String,
        @Query("include") include: String = "anilist"
    ): Response<ArmEntry>

    // /ids?source=myanimelist&id=...&include=imdb  → single ArmEntry
    @GET("ids")
    suspend fun resolveMalToImdb(
        @Query("source") source: String = "myanimelist",
        @Query("id") malId: String,
        @Query("include") include: String = "imdb"
    ): Response<ArmEntry>

    // /ids?source=kitsu&id=...&include=myanimelist  → single ArmEntry
    @GET("ids")
    suspend fun resolveKitsuToMal(
        @Query("source") source: String = "kitsu",
        @Query("id") kitsuId: String,
        @Query("include") include: String = "myanimelist"
    ): Response<ArmEntry>

    // /ids?source=kitsu&id=...&include=anilist  → single ArmEntry
    @GET("ids")
    suspend fun resolveKitsuToAnilist(
        @Query("source") source: String = "kitsu",
        @Query("id") kitsuId: String,
        @Query("include") include: String = "anilist"
    ): Response<ArmEntry>

    // /ids?source=kitsu&id=...&include=imdb  → single ArmEntry
    @GET("ids")
    suspend fun resolveKitsuToImdb(
        @Query("source") source: String = "kitsu",
        @Query("id") kitsuId: String,
        @Query("include") include: String = "imdb"
    ): Response<ArmEntry>
}

@JsonClass(generateAdapter = true)
data class ArmEntry(
    @Json(name = "season") val season: Int? = null,
    @Json(name = "myanimelist") val myanimelist: Int? = null,
    @Json(name = "anilist") val anilist: Int? = null,
    @Json(name = "kitsu") val kitsu: Int? = null,
    @Json(name = "imdb") val imdb: String? = null
)
