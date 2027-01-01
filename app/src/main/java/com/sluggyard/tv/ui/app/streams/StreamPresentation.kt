package com.sluggyard.tv.ui.app.streams

import com.sluggyard.tv.core.streamresolution.StreamCacheState

/** Pure TV presentation helpers for rewrite stream rows. */
object StreamPresentation {
    fun detailLine(candidate: StreamCandidate): String {
        val size = candidate.videoSizeBytes?.takeIf { it > 0L }?.let(::formatFileSize)
        val seeds = candidate.seeders?.takeIf { it > 0 }?.let { "$it seeds" }
        val source = candidate.sourceLabel.takeIf { it.isNotBlank() }
        val language = languageHint(candidate)
        val audio = audioLayoutHint(candidate)
        val detail = candidate.detailLabel
            ?.takeIf { it.isNotBlank() && it != candidate.title }
            ?.takeIf { language == null || !it.contains(language, ignoreCase = true) }
        return listOfNotNull(source, size, seeds, language, audio, detail).joinToString(" · ")
    }

    /** "4K Dolby Vision", "1080p": what the viewer gets, in words. Null when the release says nothing. */
    fun qualityLabel(candidate: StreamCandidate): String? {
        val text = listOfNotNull(candidate.title, candidate.detailLabel, candidate.filename, candidate.streamDescription)
            .joinToString(" ")
            .lowercase()
        val resolution = when {
            Regex("""\b(2160p?|4k|uhd)\b""").containsMatchIn(text) -> "4K"
            Regex("""\b1440p?\b""").containsMatchIn(text) -> "1440p"
            Regex("""\b(1080[pi]?|fhd)\b""").containsMatchIn(text) -> "1080p"
            Regex("""\b720p?\b""").containsMatchIn(text) -> "720p"
            Regex("""\b(480|576)p?\b""").containsMatchIn(text) -> "SD"
            else -> null
        }
        val range = when {
            Regex("""\b(dv|dovi|dolby[ ._-]?vision)\b""").containsMatchIn(text) -> "Dolby Vision"
            Regex("""\bhdr(10)?(\+|plus)?\b""").containsMatchIn(text) -> "HDR"
            else -> null
        }
        return listOfNotNull(resolution, range).joinToString(" ").takeIf { it.isNotBlank() }
    }

    /** Sort key for [qualityLabel], best first. */
    fun qualityRank(candidate: StreamCandidate): Int {
        val label = qualityLabel(candidate) ?: return 1
        val resolution = when {
            label.startsWith("4K") -> 50
            label.startsWith("1440p") -> 40
            label.startsWith("1080p") -> 30
            label.startsWith("720p") -> 20
            label.startsWith("SD") -> 10
            else -> 1
        }
        return resolution + if ("Dolby" in label) 2 else if ("HDR" in label) 1 else 0
    }

    /** Best-effort language / audio tag from title/detail for Sources rows. */
    fun languageHint(candidate: StreamCandidate): String? {
        val text = buildString {
            append(candidate.title)
            append(' ')
            append(candidate.detailLabel.orEmpty())
        }
        return when {
            Regex("\\bdual[- ]?audio\\b", RegexOption.IGNORE_CASE).containsMatchIn(text) -> "Dual Audio"
            Regex("\\bmulti[- ]?(?:audio|sub)", RegexOption.IGNORE_CASE).containsMatchIn(text) -> "Multi"
            Regex("\\beng(?:lish)?\\b", RegexOption.IGNORE_CASE).containsMatchIn(text) -> "Eng"
            Regex("\\b(?:esp|spa|spanish|latino)\\b", RegexOption.IGNORE_CASE).containsMatchIn(text) -> "Esp"
            Regex("\\bjpn|japanese\\b", RegexOption.IGNORE_CASE).containsMatchIn(text) -> "Jpn"
            else -> null
        }
    }

    /** Best-effort audio-layout chip from title/detail/filename — Atmos > 7.1 > 5.1 > Stereo. */
    fun audioLayoutHint(candidate: StreamCandidate): String? {
        val text = buildString {
            append(candidate.title)
            append(' ')
            append(candidate.detailLabel.orEmpty())
            append(' ')
            append(candidate.streamDescription.orEmpty())
            append(' ')
            append(candidate.filename.orEmpty())
        }
        return when {
            Regex(
                "\\b(atmos|truehd|dts[\\s._-]?x|dts[\\s._-]?hd[\\s._-]?ma)\\b",
                RegexOption.IGNORE_CASE,
            ).containsMatchIn(text) -> "Atmos"
            Regex("\\b7\\.1(?:\\s*\\.\\s*\\d+)?\\b", RegexOption.IGNORE_CASE).containsMatchIn(text) -> "7.1"
            Regex("\\b5\\.1(?:\\s*\\.\\s*\\d+)?\\b", RegexOption.IGNORE_CASE).containsMatchIn(text) -> "5.1"
            Regex("\\b(2\\.0|stereo)\\b", RegexOption.IGNORE_CASE).containsMatchIn(text) -> "Stereo"
            else -> null
        }
    }

    fun cacheLabel(state: StreamCacheState): String? = when (state) {
        StreamCacheState.CACHED -> "Instant"
        StreamCacheState.NOT_CACHED -> "Download"
        StreamCacheState.CHECKING -> "Checking"
        StreamCacheState.UNKNOWN -> "Cache unknown"
        StreamCacheState.NOT_APPLICABLE -> null
    }

    fun formatFileSize(bytes: Long): String = when {
        bytes >= 1_073_741_824L -> "%.1f GB".format(bytes / 1_073_741_824.0)
        bytes >= 1_048_576L -> "%.1f MB".format(bytes / 1_048_576.0)
        bytes >= 1024L -> "%.1f KB".format(bytes / 1024.0)
        else -> "$bytes B"
    }
}
