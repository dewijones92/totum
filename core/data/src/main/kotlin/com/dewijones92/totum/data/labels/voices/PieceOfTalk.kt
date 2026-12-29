package com.dewijones92.totum.data.labels.voices

import com.dewijones92.totum.data.transcript.Cue
import com.dewijones92.totum.domain.SkipSegment

/** What the AI at home gets to read of a transcript (ADR 343). */
public sealed interface PieceOfTalk {
    public data class Words(val text: String) : PieceOfTalk

    public data class Nothing(val why: VoicesOutcome) : PieceOfTalk

    public companion object {
        /**
         * First every line that touches one of [sections] goes out, whole. Then the middle of what is left is taken, so
         * that nobody is judged by an advert. Nothing is sent when too little is left, or no English.
         */
        public fun of(cues: List<Cue>, sections: List<SkipSegment>): PieceOfTalk {
            val left = cues.filter { cue -> sections.none(cue::touches) }.words()
            return when {
                left.length >= LEAST && left.isEnglish() -> Words(left.middle())
                left.length >= LEAST -> Nothing(VoicesOutcome.NOT_ENGLISH)
                cues.words().length >= LEAST -> Nothing(VoicesOutcome.NEARLY_ALL_SKIPPED)
                else -> Nothing(VoicesOutcome.TOO_SHORT)
            }
        }

        private const val LEAST = 600
    }
}

private fun Cue.touches(section: SkipSegment): Boolean =
    startMs < section.end.inWholeMilliseconds && maxOf(endMs, startMs + 1) > section.start.inWholeMilliseconds

private fun List<Cue>.words(): String = joinToString(" ") { it.text }

private fun String.middle(): String = drop(maxOf(0, (length - MIDDLE) / 2)).take(MIDDLE)

/** Only English was measured. One word in twelve is far below any English talk, and above every other language. */
private fun String.isEnglish(): Boolean {
    val words = WORD.findAll(lowercase()).map { it.value }.toList()
    return words.count { it in ENGLISH } * ONE_IN >= words.size
}

private const val MIDDLE = 1_000
private const val ONE_IN = 12
private val WORD = Regex("""\p{L}+""")
private val ENGLISH = setOf("the", "and", "that", "you", "this", "they", "what", "with", "it", "to", "have", "of")
