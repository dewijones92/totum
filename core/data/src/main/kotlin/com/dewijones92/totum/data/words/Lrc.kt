package com.dewijones92.totum.data.words

import com.dewijones92.totum.data.transcript.Cue

/**
 * Words with a time before each line, `[01:02.34]words`. A line may have several times (a chorus), a time with
 * nothing after it ends the line before, and `[offset:+200]` says that all of it comes 200 ms sooner. Rows with the
 * same time, such as two singers or a translation, are one line of several rows.
 */
public object Lrc {
    private const val STAMP = """(\d{1,3}):(\d{1,2})(?:[.:](\d{1,3}))?"""
    private val STAMPED = Regex("""^((?:\s*\[$STAMP])+)(.*)$""")
    private val ONE_STAMP = Regex("""\[$STAMP]""")
    private val WORD_STAMP = Regex("""<$STAMP>""")
    private val OFFSET = Regex("""^\s*\[offset:\s*([+-]?\d{1,7})\s*]\s*$""", RegexOption.IGNORE_CASE)
    private val SPACES = Regex("""\s+""")

    /** [songMs] ends the last line; without it that line is shown for a while. */
    public fun parse(text: String, songMs: Long?): List<Cue> {
        val rows = text.lines()
        val sooner = rows.firstNotNullOfOrNull { OFFSET.matchEntire(it) }?.groupValues?.get(1)?.toLong() ?: 0
        val starts = rows.flatMap(::startsOf)
            .map { (at, words) -> (at - sooner).coerceAtLeast(0) to words }
            .groupBy({ it.first }, { it.second })
            .toSortedMap().toList()
        return starts.mapIndexedNotNull { i, (at, rowsThen) ->
            val words = rowsThen.filter { it.isNotEmpty() }.joinToString("\n")
            val end = starts.getOrNull(i + 1)?.first ?: maxOf(songMs ?: 0, at + LAST_LINE_MS)
            Cue(at, end, words).takeIf { words.isNotEmpty() }
        }
    }

    private fun startsOf(row: String): List<Pair<Long, String>> {
        val found = STAMPED.matchEntire(row) ?: return emptyList()
        val words = found.groupValues.last().replace(WORD_STAMP, " ").replace(SPACES, " ").trim()
        return ONE_STAMP.findAll(found.groupValues[1]).map { it.toMs() to words }.toList()
    }

    private fun MatchResult.toMs(): Long {
        val (minutes, seconds, part) = destructured
        val ms = part.padEnd(MS_DIGITS, '0').ifEmpty { "0" }.toLong()
        return (minutes.toLong() * SECONDS_PER_MINUTE + seconds.toLong()) * MS_PER_SECOND + ms
    }

    private const val MS_DIGITS = 3
    private const val SECONDS_PER_MINUTE = 60
    private const val MS_PER_SECOND = 1_000
    private const val LAST_LINE_MS = 10_000L
}
