package com.sluggyard.tv.ui.app.streams

import com.sluggyard.tv.ui.app.streams.ReleaseTitleMatcher.Match
import kotlin.test.Test
import kotlin.test.assertEquals

class ReleaseTitleMatcherTest {
    private fun check(expected: Match, title: String, year: Int?, vararg names: String) = names.forEach {
        assertEquals(expected, ReleaseTitleMatcher.movie(listOf(it), title, year), "$title ($year) <- $it")
    }

    @Test
    fun theRightMovieIsRecognised() {
        check(Match.RIGHT, "Dune: Part Two", 2024, "Dune.Part.Two.2024.2160p.WEB-DL.mkv")
        check(Match.RIGHT, "The Batman", 2022, "The Batman (2022) 2160p", "Batman.2022.1080p", "[site.com] The.Batman.2022.2160p")
        check(Match.RIGHT, "Blade Runner 2049", 2017, "Blade.Runner.2049.2017.2160p.BluRay")
        check(Match.RIGHT, "1917", 2019, "1917.2019.2160p.UHD.BluRay")
        check(Match.RIGHT, "2012", 2009, "2012.2009.1080p.BluRay")
        check(Match.RIGHT, "Wonder Woman 1984", 2020, "Wonder.Woman.1984.2020.2160p")
        check(Match.RIGHT, "Amélie", 2001, "Amelie.2001.1080p.BluRay")
        check(Match.RIGHT, "Ocean's Eleven", 2001, "Oceans.Eleven.2001.1080p")
        check(Match.RIGHT, "Aliens", 1986, "Aliens.Special.Edition.1986.2160p")
        check(Match.RIGHT, "Parasite", 2019, "Parasite.2020.2160p.BluRay")
        check(Match.RIGHT, "기생충", 2019, "기생충.2019.2160p")
    }

    @Test
    fun sequelsRemakesAndNeighboursAreRefused() {
        check(Match.WRONG, "Alien", 1979, "Aliens.1986.2160p", "Alien.Romulus.2024.2160p", "Alien.3.1992.1080p")
        check(Match.WRONG, "Dune", 2021, "Dune.1984.2160p", "Dune.Part.Two.2024.2160p")
        check(Match.WRONG, "The Lion King", 1994, "The.Lion.King.2019.2160p")
        check(Match.WRONG, "Wicked", 2024, "Wicked.For.Good.2025.2160p")
        check(Match.WRONG, "Wonder Woman", 2017, "Wonder.Woman.1984.2020.2160p")
        check(Match.WRONG, "Blade Runner", 1982, "Blade.Runner.2049.2017.2160p")
        check(Match.WRONG, "Gladiator", 2000, "Gladiator II 2160p WEB-DL", "Gladiator.2.2160p")
        check(Match.WRONG, "Rocky", null, "Rocky.III.1080p")
        check(Match.WRONG, "Kill Bill: Vol. 1", 2003, "Kill.Bill.Vol.2.2004.1080p", "Kill Bill Volume 2 1080p")
        check(
            Match.WRONG, "Harry Potter and the Deathly Hallows: Part 1", 2010,
            "Harry.Potter.and.the.Deathly.Hallows.Part.2.2011.2160p",
        )
        check(Match.WRONG, "Fear Street: 1994", 2021, "Fear.Street.Part.Two.1978.2021.1080p")
    }

    @Test
    fun namesThatDoNotSayStayUsable() {
        check(Match.UNSURE, "Twilight", 2008, "Crepusculo [4K][2160p]", "Twilight Saga (2008-2012) 2160p", "Twilight.2160p")
        check(Match.UNSURE, "Wonder Woman 1984", 2020, "WW84.2020.2160p")
        check(Match.UNSURE, "Kill Bill: Vol. 1", 2003, "Kill.Bill.Volume.1.2003.1080p")
        check(Match.UNSURE, "Parasite", 2019, "Gisaengchung.2019.2160p", "💾 32 GB")
    }

    @Test
    fun theFileInsideAPackDecides() {
        assertEquals(
            Match.WRONG,
            ReleaseTitleMatcher.movie(listOf("Alien.Resurrection.1997.mkv", "Alien Collection 1979-2024"), "Alien", 1979),
        )
        assertEquals(
            Match.RIGHT,
            ReleaseTitleMatcher.movie(listOf("Alien.1979.mkv", "Alien Collection 1979-2024"), "Alien", 1979),
        )
    }

    @Test
    fun episodesMustCoverTheRequestedOne() {
        fun episode(name: String) = ReleaseTitleMatcher.episode(listOf(name), 1, 5)
        listOf("Show.S01E05.1080p", "Show S01 E05", "Show.S01E01-E08.1080p", "Show.S01E04E05.720p", "Show_s1e5_x")
            .forEach { assertEquals(Match.RIGHT, episode(it), it) }
        listOf("Show.S01E06.1080p", "Show.S02E05.1080p", "Show.S01E01-1080p", "Show.S01E04 - 10bit")
            .forEach { assertEquals(Match.WRONG, episode(it), it) }
        listOf("Show.S01.COMPLETE.1080p", "Show.Season.1", "Show - 05").forEach { assertEquals(Match.UNSURE, episode(it), it) }
    }
}
