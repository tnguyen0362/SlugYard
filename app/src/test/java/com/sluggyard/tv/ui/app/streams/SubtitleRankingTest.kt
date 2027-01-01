package com.sluggyard.tv.ui.app.streams

import com.sluggyard.tv.core.addonprotocol.AddonSubtitleTrack
import com.sluggyard.tv.core.addonprotocol.StremioResponseDecoder
import com.sluggyard.tv.data.remote.api.TheIntroDbSegment
import com.sluggyard.tv.data.repository.theIntroDbInterval
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class SubtitleRankingTest {
    private fun track(id: String, release: String?, exact: Boolean = false) =
        AddonSubtitleTrack(id, "eng", "https://s/$id", "srt", release, exact)

    private fun best(playing: String, vararg tracks: AddonSubtitleTrack) =
        rankSubtitles(tracks.toList(), listOf("en"), playing).map { it.id }

    @Test
    fun `the subtitle timed for the playing release comes first`() {
        val hdtv = track("hdtv", "Show.E01.HDTV-NEXT")
        val viu = track("viu", "Show.S01E01.1080p.VIU.WEB-DL.AAC-AYM")
        val netflix = track("nf", "Show.S01E01.1080p.NF.WEB-DL.DDP5.1-ABC")
        assertEquals("nf", best("Show.S01E01.2160p.NF.WEB-DL-XYZ.mkv", hdtv, viu, netflix).first())
        assertEquals("viu", best("Show.S01E01.720p.VIU.WEB-DL-QQQ.mkv", hdtv, viu, netflix).first())
        assertEquals("hdtv", best("Show.E01.HDTV.x264-NEXT.mkv", viu, hdtv, netflix).first())
        assertEquals("exact", best("Show.S01E01.NF.WEB-DL.mkv", netflix, track("exact", null, exact = true)).first())
    }

    @Test
    fun `an address is never mistaken for a file type`() {
        val payload = """{"subtitles":[
            {"id":"1","lang":"eng","url":"https://subs5.strem.io/en/download/src-api/file/19","m":"h",
             "subtitleFileName":"Show.S01E01.VIU.srt","movieReleaseName":"Show.S01E01.VIU"},
            {"id":"2","lang":"eng","url":"https://subs5.strem.io/en/download/src-api/file/20"}]}"""
        val (named, bare) = StremioResponseDecoder.subtitles(Json.parseToJsonElement(payload).jsonObject)
        assertEquals("srt" to "Show.S01E01.VIU", named.format to named.releaseName)
        assertEquals(true, named.madeForThisFile)
        assertNull(bare.format)
    }

    @Test
    fun `skip times ignore placeholders and fill in open ends`() {
        fun segment(start: Long?, end: Long?) = listOf(TheIntroDbSegment(start, end))
        assertEquals(0.0 to 65.054, theIntroDbInterval(segment(null, 65_054), "intro")!!.let { it.startTime to it.endTime })
        assertNull(theIntroDbInterval(segment(0, 0), "recap"))
        assertNull(theIntroDbInterval(segment(10_000, null), "intro"))
        assertEquals(3_132.35, theIntroDbInterval(segment(3_132_350, null), "outro")!!.startTime)
    }
}
