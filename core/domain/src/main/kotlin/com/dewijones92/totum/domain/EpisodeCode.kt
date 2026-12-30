package com.dewijones92.totum.domain

public data class EpisodeCode(val season: Int, val episode: Int)

public data class EpisodeMark(val code: EpisodeCode, val range: IntRange)

/** S01E02, S01 E02 and 1x03. One digit after the x is no episode: 2x4 is a size. */
public fun episodeMarkIn(name: String): EpisodeMark? {
    if (!mayHoldACode(name)) return null
    val found = SEASON_EPISODE.find(name) ?: SEASON_THEN_EPISODE.find(name) ?: CROSS_FORM.find(name) ?: return null
    return EpisodeMark(EpisodeCode(found.groupValues[1].toInt(), found.groupValues[2].toInt()), found.range)
}

public fun episodeCodeOf(name: String): EpisodeCode? = episodeMarkIn(name)?.code

/** For a name that begins with a title. With nothing before it or a year after it, 10x10 may be a film's own name. */
public fun episodeMarkAfterTitle(name: String): EpisodeMark? = episodeMarkIn(name)?.takeIf { mark ->
    val before = name.take(mark.range.first)
    val after = name.drop(mark.range.last + 1)
    val standsAlone = before.lastOrNull()?.isLetterOrDigit() != true && after.firstOrNull()?.isLetterOrDigit() != true
    val crossed = name.substring(mark.range).any { it in "xX" }
    standsAlone && (!crossed || (before.any(Char::isLetterOrDigit) && !LATER_YEAR.containsMatchIn(after)))
}

private fun mayHoldACode(name: String): Boolean = (1 until name.lastIndex).any { i ->
    name[i] in "eExX" && (mayBeADigit(name[i - 1]) || isBetween(name[i - 1])) && mayBeADigit(name[i + 1])
}

private fun isBetween(char: Char): Boolean = char.isWhitespace() || char in "._-"

private fun mayBeADigit(char: Char): Boolean = char in '0'..'9' || char.code >= ASCII_END

private const val ASCII_END = 128

public fun showTitleOf(release: String): String? {
    val cut = SEASON_MARK.find(release)?.range?.first ?: return null
    return release.substring(0, cut)
        .replace(YEAR, " ")
        .replace(SEPARATORS, " ")
        .trim()
        .lowercase()
        .replace(SPACES, " ")
        .ifBlank { null }
}

private val SEASON_EPISODE = Regex("""[Ss](\d{1,2})[Ee](\d{1,3})""")
private val SEASON_THEN_EPISODE = Regex("""(?<![A-Za-z0-9])[Ss](\d{1,2})[\s._-]{1,3}[Ee](\d{1,3})(?!\d)""")
private val LATER_YEAR = Regex("""(?<!\d)(19|20)\d{2}(?![\dxX])""")
private val CROSS_FORM = Regex("""(?<!\d)(\d{1,2})[xX](\d{2})(?!\d)""")
private val SEASON_MARK = Regex("""(?i)\bS\d{1,2}(E\d{1,3})?\b|\bSeason\s*\d|(?<!\d)\d{1,2}x\d{2}(?!\d)""")
private val YEAR = Regex("""[(\[]?\b(19|20)\d{2}\b[)\]]?""")
private val SEPARATORS = Regex("""[._\-()\[\]]""")
private val SPACES = Regex("""\s+""")
