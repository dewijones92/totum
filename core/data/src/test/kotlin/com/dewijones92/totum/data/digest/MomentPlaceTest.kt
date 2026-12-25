package com.dewijones92.totum.data.digest

import org.junit.Assert.assertEquals
import org.junit.Test

class MomentPlaceTest {

    private val refrain = "and that is how you sail a boat home"

    private fun talk(vararg said: Pair<Int, String>): List<TextBlock> {
        val at = said.toMap()
        return (0 until 1_260).map { TextBlock(it * 20, "small talk number $it " + at[it * 20].orEmpty()) }
    }

    private fun placed(blocks: List<TextBlock>, givenSec: Int, quote: String = refrain) =
        MomentPlace.of(blocks, TranscriptMoment(givenSec, quote))

    @Test
    fun `a quote said once is placed where it is said, whatever second the model gave`() {
        val blocks = talk(23_460 to refrain)

        assertEquals(MomentPlace(23_460, MomentRule.NEAR_AS_GIVEN, 1), placed(blocks, 23_460))
        assertEquals(MomentPlace(23_460, MomentRule.NEAR_AS_MINUTES, 1), placed(blocks, 391))
        listOf(0, 2_880, 25_199).forEach {
            assertEquals(MomentPlace(23_460, MomentRule.ONLY_PLACE, 1), placed(blocks, it))
        }
    }

    @Test
    fun `a quote said twice is placed by the second given`() {
        val blocks = talk(1_200 to refrain, 23_460 to refrain)

        assertEquals(MomentPlace(1_200, MomentRule.NEAR_AS_GIVEN, 2), placed(blocks, 1_210))
        assertEquals(MomentPlace(23_460, MomentRule.NEAR_AS_GIVEN, 2), placed(blocks, 23_460))
    }

    @Test
    fun `hours and minutes read as minutes and seconds find the later of two places`() {
        val blocks = talk(1_200 to refrain, 23_460 to refrain)

        assertEquals(MomentPlace(23_460, MomentRule.NEAR_AS_MINUTES, 2), placed(blocks, 391))
    }

    @Test
    fun `of two readings that both come near a place, the closer one counts`() {
        val blocks = talk(420 to refrain, 23_460 to refrain)

        assertEquals(MomentPlace(23_460, MomentRule.NEAR_AS_MINUTES, 2), placed(blocks, 391))
        assertEquals(MomentPlace(420, MomentRule.NEAR_AS_GIVEN, 2), placed(blocks, 420))
    }

    @Test
    fun `a quote said twice, with neither reading near one, is dropped and never guessed`() {
        val blocks = talk(1_200 to refrain, 23_460 to refrain)

        assertEquals(MomentPlace(null, MomentRule.SAID_ELSEWHERE, 2), placed(blocks, 9_000))
    }

    @Test
    fun `a quote that is not in the transcript is dropped`() {
        assertEquals(MomentPlace(null, MomentRule.NOT_SAID, 0), placed(talk(), 1_200, "the dog ate my homework"))
        assertEquals(MomentPlace(null, MomentRule.NOT_SAID, 0), placed(emptyList(), 0))
    }

    @Test
    fun `a quote the model tidied is still found by its words near the second given`() {
        val blocks = talk(1_200 to refrain)

        assertEquals(
            MomentPlace(1_200, MomentRule.WORDS_NEARBY, 0),
            placed(blocks, 1_210, "that is how to sail a boat home"),
        )
    }

    @Test
    fun `a right second is kept when the quote was tidied and its exact words are said elsewhere`() {
        val tidied = "we went to paris"
        val spring = 3_000 to "we, um, went to Paris in spring"

        assertEquals(
            MomentPlace(3_000, MomentRule.HELD_THERE, 1),
            placed(talk(500 to "we went to Paris last year", spring), 3_000, tidied),
        )
        assertEquals(
            MomentPlace(3_000, MomentRule.HELD_THERE, 2),
            placed(talk(500 to "we went to Paris last year", spring, 9_000 to "so we went to Paris"), 3_005, tidied),
        )
    }

    @Test
    fun `an earlier line that shares most of the words does not take the moment`() {
        val blocks = talk(1_160 to "a boat is how you sail and that is that", 1_200 to refrain)

        assertEquals(1_200, placed(blocks, 1_200).atSec)
    }

    @Test
    fun `a quote that runs over two lines is placed where it starts`() {
        val blocks = listOf(
            TextBlock(0, "hello"),
            TextBlock(20, "and that is how"),
            TextBlock(40, "you sail a boat home"),
        )

        assertEquals(MomentPlace(20, MomentRule.NEAR_AS_GIVEN, 1), placed(blocks, 40))
    }
}
