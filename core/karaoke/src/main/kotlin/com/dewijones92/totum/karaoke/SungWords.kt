package com.dewijones92.totum.karaoke

import com.dewijones92.totum.common.Timed

/** What is sung on one breath of time: a character with how it is read, a syllable, or a whole line. */
public data class SungPart(
    public val text: String,
    override val startMs: Long,
    override val endMs: Long,
    /** How a Chinese character is read, written above it. */
    public val reading: String? = null,
    public val spaceAfter: Boolean = false,
    /** The singer pauses before it in the middle of the line. */
    public val pauseBefore: Boolean = false,
) : Timed

public data class SungLine(public val parts: List<SungPart>) : Timed {
    init {
        require(parts.isNotEmpty()) { "a line has at least one part" }
    }

    override val startMs: Long get() = parts.first().startMs
    override val endMs: Long get() = parts.last().endMs

    public val text: String =
        parts.joinToString("") { if (it.spaceAfter) it.text + " " else it.text }.trim()

    /**
     * How many parts are sung: 2.4 is two, and 40 % of the third. The colour crosses a part evenly, then waits at
     * its edge until the next one starts.
     */
    public fun sungAt(positionMs: Long): Float {
        parts.forEachIndexed { index, part ->
            if (positionMs < part.startMs) return index.toFloat()
            if (positionMs < part.endMs) {
                return index + (positionMs - part.startMs).toFloat() / (part.endMs - part.startMs)
            }
        }
        return parts.size.toFloat()
    }

    public fun later(byMs: Long): SungLine =
        SungLine(parts.map { it.copy(startMs = it.startMs + byMs, endMs = it.endMs + byMs) })

    public companion object {
        /** A line of which only the start is known: it takes its colour at once, not at a guessed pace. */
        public fun allAtOnce(text: String, startMs: Long): SungLine =
            SungLine(listOf(SungPart(text, startMs, startMs)))
    }
}
