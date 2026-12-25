package com.dewijones92.totum.data.digest

import kotlin.math.abs

internal enum class MomentRule(val says: String) {
    ONLY_PLACE("the only place that says it"),
    NEAREST_AS_GIVEN("the place nearest to the second given"),
    NEAREST_AS_MINUTES("the place nearest to the second given, read as minutes"),
    WORDS_NEARBY("most of its words are near the second given"),
    SAID_ELSEWHERE("it is said in several places and none is near"),
    NOT_SAID("it is not in the transcript near the second given"),
}

internal data class MomentPlace(val atSec: Int?, val rule: MomentRule, val places: Int) {
    companion object {
        private const val MIN_QUOTE_WORDS = 3
        private const val QUOTE_MATCH = 0.6
        private const val NEAR_BLOCKS = 2
        private const val NEAR_SEC = 60L
        private const val SECONDS_PER_MINUTE = 60L
        private val notAWord = Regex("[^\\p{L}\\p{N}']+")

        fun of(blocks: List<TextBlock>, moment: TranscriptMoment): MomentPlace {
            val quoted = words(moment.quote)
            if (quoted.size < MIN_QUOTE_WORDS || blocks.isEmpty()) return MomentPlace(null, MomentRule.NOT_SAID, 0)
            val places = whereSaid(blocks, quoted)
            return when (places.size) {
                0 -> byWordsNearby(nearby(blocks, quoted, moment.atSec), places, MomentRule.NOT_SAID)
                1 -> MomentPlace(places.single(), MomentRule.ONLY_PLACE, 1)
                else -> nearest(places, moment.atSec) ?: byWordsNearby(
                    nearby(blocks, quoted, moment.atSec)?.takeIf { it in places },
                    places,
                    MomentRule.SAID_ELSEWHERE,
                )
            }
        }

        private fun byWordsNearby(at: Int?, places: List<Int>, otherwise: MomentRule) =
            MomentPlace(at, if (at == null) otherwise else MomentRule.WORDS_NEARBY, places.size)

        private fun whereSaid(blocks: List<TextBlock>, quoted: List<String>): List<Int> {
            val said = blocks.flatMap { block -> words(block.text).map { it to block.startSec } }
            return (0..said.size - quoted.size)
                .filter { start -> quoted.indices.all { said[start + it].first == quoted[it] } }
                .map { said[it].second }.distinct()
        }

        private fun nearest(places: List<Int>, givenSec: Int): MomentPlace? {
            val asGiven = places.minBy { abs(it - givenSec.toLong()) }
            val asMinutes = places.minBy { abs(it - givenSec * SECONDS_PER_MINUTE) }
            val offAsGiven = abs(asGiven - givenSec.toLong())
            val offAsMinutes = abs(asMinutes - givenSec * SECONDS_PER_MINUTE)
            return when {
                minOf(offAsGiven, offAsMinutes) > NEAR_SEC -> null
                offAsGiven <= offAsMinutes -> MomentPlace(asGiven, MomentRule.NEAREST_AS_GIVEN, places.size)
                else -> MomentPlace(asMinutes, MomentRule.NEAREST_AS_MINUTES, places.size)
            }
        }

        private fun nearby(blocks: List<TextBlock>, quoted: List<String>, givenSec: Int): Int? {
            val nearest = blocks.indexOfLast { it.startSec <= givenSec }.coerceAtLeast(0)
            val window = blocks.subList(maxOf(0, nearest - NEAR_BLOCKS), minOf(blocks.size, nearest + NEAR_BLOCKS + 1))
            if (!mostly(quoted, window.flatMap { words(it.text) }.toSet())) return null
            return (window.firstOrNull { mostly(quoted, words(it.text).toSet()) } ?: blocks[nearest]).startSec
        }

        private fun mostly(quoted: List<String>, said: Set<String>): Boolean =
            quoted.count { it in said }.toDouble() / quoted.size >= QUOTE_MATCH

        private fun words(text: String): List<String> = text.lowercase().split(notAWord).filter { it.isNotEmpty() }
    }
}
