package com.sluggyard.tv.ui.app.streams

import java.text.Normalizer

/**
 * Checks that a release is the title the viewer asked for. Source lists are looked up by id, but
 * they still return sequels, remakes, sagas and neighbouring episodes filed under the wrong one.
 *
 * Only a clear contradiction rejects a release. A name that says nothing either way (a translated
 * title, no year) stays usable but ranks below one that matches.
 */
internal object ReleaseTitleMatcher {
    enum class Match { WRONG, UNSURE, RIGHT }

    fun movie(names: List<String>, title: String, year: Int?): Match {
        // The first name that settles it wins: the file itself outranks the pack it sits in.
        return names.asSequence()
            .filter { it.isNotBlank() }
            .map { movieName(it, title, year) }
            .firstOrNull { it != Match.UNSURE }
            ?: Match.UNSURE
    }

    /** [names] in order of trust: a pack's file name outranks the pack's own name. */
    fun episode(names: List<String>, season: Int?, episode: Int?): Match {
        if (season == null || episode == null) return Match.UNSURE
        for (name in names) {
            val marks = EPISODE_MARK.findAll(name.lowercase()).toList()
            if (marks.isEmpty()) continue
            val covered = marks.any { mark ->
                val first = mark.groupValues[2].toInt()
                val last = mark.groupValues[3].toIntOrNull() ?: first
                mark.groupValues[1].toInt() == season && episode in first..maxOf(first, last)
            }
            return if (covered) Match.RIGHT else Match.WRONG
        }
        return Match.UNSURE
    }

    @Volatile private var titlePattern: Pair<String, Regex?> = "" to null

    /**
     * [text] without the title itself, so "Raw", "Cam", "Saw 3D" and "The Italian Job" are not read
     * as release tags. Only the first mention in each line goes; a real tag comes after it.
     */
    fun withoutTitle(text: String, title: String): String {
        val cached = titlePattern
        val pattern = if (cached.first == title) {
            cached.second
        } else {
            val words = title.lowercase().split(NON_WORD).filter(String::isNotEmpty)
            val built = if (words.isEmpty()) null else Regex(
                words.joinToString("[^\\p{L}\\p{N}\\n]+", "(?<![\\p{L}\\p{N}])", "(?![\\p{L}\\p{N}])") { Regex.escape(it) },
                RegexOption.IGNORE_CASE,
            )
            built.also { titlePattern = title to it }
        }
        return pattern?.let { regex -> text.lineSequence().joinToString("\n") { regex.replaceFirst(it, " ") } } ?: text
    }

    private fun movieName(name: String, title: String, year: Int?): Match {
        val wanted = tokens(title).dropArticle()
        if (wanted.isEmpty()) return Match.UNSURE
        val found = tokens(name.replace(LEADING_TAG, " ")).dropArticle()
        val startsWithTitle = found.take(wanted.size) == wanted
        val rest = if (startsWithTitle) found.drop(wanted.size) else found
        val years = rest.mapNotNull { it.toIntOrNull()?.takeIf { value -> value in 1900..2099 } }
        // Words between the title and the year or the technical tags: "New Moon", "2", "Extended".
        val extra = if (!startsWithTitle) emptyList() else rest
            .takeWhile { it.toIntOrNull()?.let { value -> value in 1900..2099 } != true && it !in STOP_WORDS }
            .filterNot { it in EDITION_WORDS }
        val isSequelNumber = extra.firstOrNull()?.let { it in SEQUEL_NUMBERS } == true ||
            (extra.firstOrNull() == "part" && extra.getOrNull(1) in SEQUEL_NUMBERS)
        val isCollection = found.any { it in COLLECTION_WORDS } || YEAR_RANGE.containsMatchIn(name)
        if (!isCollection && !startsWithTitle && found.firstOrNull() == wanted.first() &&
            namesAnotherPart(wanted, found)
        ) {
            return Match.WRONG
        }

        if (year == null || years.isEmpty()) {
            return if (isSequelNumber && !isCollection) Match.WRONG else Match.UNSURE
        }
        return when {
            year in years -> if (startsWithTitle && extra.isEmpty() && !isCollection) Match.RIGHT else Match.UNSURE
            isCollection -> Match.UNSURE
            // Release years differ by one between countries; a different subtitle does not.
            years.any { it == year - 1 || it == year + 1 } -> when {
                !startsWithTitle -> Match.UNSURE
                extra.isEmpty() -> Match.RIGHT
                else -> Match.WRONG
            }
            else -> Match.WRONG
        }
    }

    /** "Kill Bill Volume 2" for "Kill Bill: Vol. 1", "Fear Street 1978" for "Fear Street: 1994". */
    private fun namesAnotherPart(wanted: List<String>, found: List<String>): Boolean {
        val name = found.takeWhile { it !in STOP_WORDS }
        val wantedParts = wanted.mapNotNullTo(mutableSetOf(), PART_NUMBERS::get)
        val foundParts = name.mapNotNullTo(mutableSetOf(), PART_NUMBERS::get)
        if (wantedParts.isNotEmpty() && foundParts.isNotEmpty() && wantedParts.none { it in foundParts }) return true
        val wantedYears = wanted.filter { it.length == 4 && it.toIntOrNull() in 1900..2099 }
        return wantedYears.isNotEmpty() && wantedYears.none { it in name } &&
            name.count { it.toIntOrNull() in 1900..2099 } >= 2
    }

    private fun tokens(text: String): List<String> =
        Normalizer.normalize(text, Normalizer.Form.NFD)
            .replace(DIACRITICS, "")
            .lowercase()
            .replace("&", " and ")
            .replace(APOSTROPHES, "")
            .split(NON_WORD)
            .filter(String::isNotEmpty)

    private fun List<String>.dropArticle(): List<String> =
        if (size > 1 && first() in ARTICLES) drop(1) else this

    private val EPISODE_MARK = Regex("""(?<![a-z0-9])s(\d{1,2})[ ._-]*e(\d{1,3})(?:(?:[ ._]*-[ ._]*e?|e)(\d{1,3})\b)?""")
    private val LEADING_TAG = Regex("""^\s*(?:\[[^\]]*]\s*)+""")
    private val DIACRITICS = Regex("\\p{M}+")
    private val APOSTROPHES = Regex("['\u2019`]")
    private val NON_WORD = Regex("[^\\p{L}\\p{N}]+")
    private val ARTICLES = setOf("the", "a", "an")
    private val YEAR_RANGE = Regex("""(?<!\d)(?:19|20)\d{2}\s*[-\u2013]\s*(?:19|20)\d{2}(?!\d)""")
    private val PART_NUMBERS = buildMap {
        listOf("one", "two", "three", "four", "five").forEachIndexed { index, word -> put(word, index + 1) }
        listOf("i", "ii", "iii", "iv", "v", "vi").forEachIndexed { index, word -> put(word, index + 1) }
        (1..9).forEach { put(it.toString(), it) }
    }
    private val SEQUEL_NUMBERS = setOf("2", "3", "4", "5", "6", "7", "8", "9", "ii", "iii", "iv", "v", "vi", "two", "three")
    private val COLLECTION_WORDS = setOf("saga", "collection", "trilogy", "duology", "quadrilogy", "anthology", "pack", "boxset")
    private val EDITION_WORDS = setOf(
        "extended", "theatrical", "directors", "director", "cut", "edition", "remastered", "unrated", "uncut",
        "final", "special", "imax", "anniversary", "criterion", "restored", "version", "the",
    )
    private val STOP_WORDS = setOf(
        "2160p", "1080p", "1080i", "720p", "480p", "576p", "4k", "uhd", "hdr", "hdr10", "dv", "bluray", "blu", "bdrip",
        "brrip", "bdremux", "remux", "web", "webrip", "webdl", "hdrip", "hdtv", "dvdrip", "x264", "x265", "h264", "h265",
        "hevc", "avc", "av1", "proper", "repack", "multi", "dual", "10bit", "amzn", "nf", "dsnp", "mkv", "mp4",
    )
}
