package com.dewijones92.totum.data.torrent

import com.dewijones92.totum.domain.episodeMarkAfterTitle

internal class ReleaseName(name: String) {
    val words: List<String> = inOneForm(name).split(SEPARATORS).filter { it.isNotEmpty() }
    private val marker: Int = words.indexOfFirst { it.isMarker() }

    val title: List<String> get() = if (marker < 0) words else words.take(marker)
    val tail: List<String> get() = if (marker < 0) words else words.drop(marker)
    val singleEpisode: Boolean get() = words.any { SINGLE_EPISODE.matches(it) }

    val isSeries: Boolean get() = marker >= 0 && EPISODE.matches(words[marker].lowercase())

    val key: String?
        get() {
            if (marker <= 0) return null
            val at = words[marker].lowercase().takeIf { YEAR.matches(it) || EPISODE.matches(it) }
            return (words.take(marker).map(String::lowercase) + listOfNotNull(at)).joinToString(" ")
        }

    val workKey: String?
        get() {
            if (marker <= 0) return null
            val at = words[marker].lowercase()
            val work = when {
                YEAR.matches(at) -> at
                EPISODE.matches(at) -> "series"
                else -> return null
            }
            return (words.take(marker).map(String::lowercase) + work).joinToString(" ")
        }

    private fun String.isMarker(): Boolean = lowercase().let {
        YEAR.matches(it) || EPISODE.matches(it) || it in QUALITY_WORDS
    }

    private companion object {
        fun inOneForm(name: String): String {
            val mark = episodeMarkAfterTitle(name) ?: return name
            if (ONE_MORE_EPISODE.matchesAt(name, mark.range.last + 1)) return name
            val (season, episode) = listOf(mark.code.season, mark.code.episode).map { "$it".padStart(2, '0') }
            return name.replaceRange(mark.range, " S${season}E$episode ")
        }

        val ONE_MORE_EPISODE = Regex("""[\s._-]*[eE]\d|\s*-\s*\d{1,3}(?![\dp])""")
        val SEPARATORS = Regex("""[\s.\-_\[\]()]+""")
        val YEAR = Regex("""(19|20)\d\d""")
        val EPISODE = Regex("""s\d{1,2}(e\d{1,3})?""")
        val SINGLE_EPISODE = Regex("""[sS]\d{1,2}[eE]\d{1,3}""")
        val QUALITY_WORDS = setOf("2160p", "1080p", "720p", "576p", "480p", "4k", "bluray", "webrip", "hdtv", "dvdrip")
    }
}
