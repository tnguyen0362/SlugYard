package com.sluggyard.tv.ui.app.streams

import com.sluggyard.tv.core.streamresolution.StreamCacheState
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class MovieAutoPickTest {
    private val dune = StreamScoringEngine.Context(
        title = "Dune: Part Two", contentType = "movie", language = "en",
        preferredSubtitleLanguage = "en", releaseYear = 2024,
    )

    private fun row(id: String, title: String, gb: Double, seeders: Int? = 100) = StreamCandidate(
        id = id, title = "$title\n💾 $gb GB", sourceLabel = "Torrentio", detailLabel = null,
        cacheState = StreamCacheState.CACHED, infoHash = "hash-$id", fileIndex = 0,
        videoSizeBytes = (gb * 1_073_741_824).toLong(), seeders = seeders,
    )

    private fun pick(context: StreamScoringEngine.Context, vararg rows: StreamCandidate) = selectAutoPlayCandidate(
        listOf(StreamGroup("torrentio", "Torrentio", StreamGroupState.Content(rows.toList()))), context,
    )?.id

    @Test
    fun picksAHighQuality4kAroundThirtyToFortyGigabytes() {
        val name = "Dune.Part.Two.2024.2160p.UHD.BluRay.x265"
        assertEquals(
            "ideal",
            pick(
                dune,
                row("huge", "Dune.Part.Two.2024.2160p.UHD.BluRay.REMUX", 84.0, 900),
                row("big", "Dune.Part.Two.2024.2160p.UHD.BluRay.REMUX", 62.0, 900),
                row("ideal", name, 34.0),
                row("small", name, 16.0, 800),
                row("tiny", "Dune.Part.Two.2024.2160p.WEBRip.x265", 3.0, 2000),
                row("hd", "Dune.Part.Two.2024.1080p.BluRay", 12.0, 3000),
            ),
        )
    }

    @Test
    fun agood1080pBeatsAnOversized4kAndATinyOne() {
        assertEquals(
            "hd",
            pick(
                dune,
                row("big", "Dune.Part.Two.2024.2160p.BluRay.REMUX", 78.0),
                row("tiny", "Dune.Part.Two.2024.2160p.WEBRip", 2.5),
                row("hd", "Dune.Part.Two.2024.1080p.BluRay", 12.0),
            ),
        )
    }

    @Test
    fun neverPicksAnEightyFiveGigabyteFileOrTheWrongMovie() {
        assertNull(pick(dune, row("huge", "Dune.Part.Two.2024.2160p.REMUX", 84.0)))
        assertNull(pick(dune, row("old", "Dune.1984.2160p.BluRay", 34.0), row("one", "Dune.Part.One.2021.2160p", 34.0)))
    }

    private fun film(title: String, year: Int, language: String = "en") = StreamScoringEngine.Context(
        title = title, contentType = "movie", language = language, preferredSubtitleLanguage = "en", releaseYear = year,
    )

    @Test
    fun aFilmNamedLikeAQualityTagStillPlays() {
        assertEquals("cam", pick(film("Cam", 2018), row("cam", "Cam.2018.1080p.WEB-DL.x264", 8.0)))
        assertNull(pick(film("Cam", 2018), row("cam", "Cam.2018.CAM.x264", 8.0)))
        assertEquals(
            "flat",
            pick(
                film("Saw 3D", 2010),
                row("3d", "Saw.3D.2010.3D.1080p.BluRay.HSBS.x264", 12.0, 900),
                row("flat", "Saw.3D.2010.1080p.BluRay.x264", 12.0),
            ),
        )
        assertEquals(
            "4k",
            pick(
                film("The Italian Job", 2003),
                row("4k", "The.Italian.Job.2003.2160p.WEB-DL.HDR.x265", 30.0),
                row("hd", "The.Italian.Job.2003.1080p.BluRay.Eng.Subs", 12.0),
            ),
        )
        assertEquals(
            "subs",
            pick(
                film("Raw", 2016, "fr"),
                row("opaque", "Raw.2016.2160p.WEB-DL.H.265", 30.0),
                row("subs", "Raw.2016.1080p.BluRay.x264.Eng.Subs", 9.0),
            ),
        )
    }

    @Test
    fun cinemaRecordingsTrailersAndHalvesLose() {
        val good = row("good", "Dune.Part.Two.2024.1080p.WEB-DL.x264", 8.0, 20)
        for (bad in listOf("1080p.HD-TS.HEVC", "1080p.TS.x264", "2160p.TRAILER.x265", "1080p.WEB-DL.SAMPLE", "1080p.BluRay.CD1.x264")) {
            assertEquals("good", pick(dune, good, row("bad", "Dune.Part.Two.2024.$bad", 9.0, 900)), bad)
        }
    }

    @Test
    fun hdrBreaksATie() {
        assertEquals(
            "a-hdr",
            pick(
                dune,
                row("a-hdr", "Dune.Part.Two.2024.2160p.WEB-DL.DV.HDR.x265", 30.0, 100),
                row("z-sdr", "Dune.Part.Two.2024.2160p.WEB-DL.x265", 30.0, 100),
            ),
        )
    }

    @Test
    fun aForeignDubNeverPlaysForAnEnglishFilm() {
        assertNull(pick(dune, row("fr", "Dune.Part.Two.2024.1080p.BluRay.FRENCH.x264", 12.0)))
    }

    @Test
    fun aKoreanTagOnAKoreanFilmIsNotAConflictButStillWaitsForSubtitles() {
        val parasite = film("Parasite", 2019, "ko")
        assertNull(pick(parasite, row("raw", "Parasite.2019.KOREAN.1080p.BluRay.x264", 12.0)))
        assertEquals("subs", pick(parasite, row("subs", "Parasite.2019.KOREAN.1080p.BluRay.Eng.Subs", 12.0)))
    }

    @Test
    fun fortyPopular1080pRowsDoNotHideTheQuiet4k() {
        val crowd = (1..60).map { row("hd$it", "Dune.Part.Two.2024.1080p.BluRay", 12.0, 500 + it) }
        val quiet = row("ideal", "Dune.Part.Two.2024.2160p.UHD.BluRay", 33.0, 40)
        assertEquals("ideal", pick(dune, *(crowd + quiet).toTypedArray()))
    }

    @Test
    fun koreanShowTakesTheRequestedEpisodeInKoreanWithEnglishSubtitles() {
        val show = StreamScoringEngine.Context(
            title = "Crash Landing on You", contentType = "series", language = "ko",
            preferredSubtitleLanguage = "en", season = 1, episode = 4,
        )
        assertEquals(StreamScoringEngine.ContentKind.K_DRAMA, StreamScoringEngine.contentKind(show))
        assertEquals(
            "netflix",
            pick(
                show,
                row("wrong", "Crash.Landing.on.You.S01E03.1080p.NF.WEB-DL", 3.0, 900),
                row("dubbed", "Crash.Landing.on.You.S01E04.1080p.English.Dubbed.WEB-DL", 3.0, 900),
                row("netflix", "Crash.Landing.on.You.S01E04.1080p.NF.WEB-DL", 3.0, 60),
            ),
        )
    }
}
