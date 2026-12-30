package com.dewijones92.totum.kids

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GuideTest {
    private fun picture(id: String) = Words[WordId(id)].let { Picture(it, it.pictures.first()) }
    private val finding = FindRound(
        Language.ENGLISH,
        listOf("train", "cow").map { Question(picture(it), listOf(picture("dog"), picture("cat")), place = 0) },
    )

    @Test
    fun `the first time everything shows itself at once, and each time after that a little later`() {
        val waits = (0..Guide.KNOWN).map { Guide(it).handAfterMs }
        assertEquals(waits.sorted(), waits)
        assertEquals(Guide.FIRST_TIME_MS, waits.first())
        assertEquals(Guide.LATER_MS, waits.last())
        assertEquals(listOf(0L, 0L, 0L), (0 until Guide.KNOWN).map { Guide(it).glowsAfterMs })
        assertTrue("a game that is known glows only after a while", Guide(Guide.KNOWN).glowsAfterMs > 0)
    }

    @Test
    fun `it is back at once after two misses or when it is asked for, however well the game is known`() {
        assertEquals(Guide.LATER_MS, Guide(Guide.KNOWN, misses = 1).handAfterMs)
        assertEquals(0L, Guide(Guide.KNOWN, misses = 2).handAfterMs)
        assertEquals(0L, Guide(Guide.KNOWN, asked = 1).handAfterMs)
    }

    @Test
    fun `the glow never comes after the hand`() {
        (0..Guide.KNOWN).forEach { times ->
            (0..2).forEach { misses ->
                val guide = Guide(times, misses)
                assertTrue("$guide", guide.glowsAfterMs <= guide.handAfterMs)
            }
        }
    }

    @Test
    fun `whoever knows a game gets no answer for nothing`() {
        assertNull(finding.shownSpot(times = 3, asked = 0))
        assertNull(finding.shownSpot(times = 3, asked = 1))
        assertEquals(0, finding.shownSpot(times = 3, asked = 2))
        assertEquals("after two misses", 0, finding.copy(misses = 2).shownSpot(times = 3, asked = 0))
    }

    @Test
    fun `the very first question is shown with its answer and the second is asked`() {
        assertEquals(0, finding.shownSpot(times = 0, asked = 0))
        assertNull(finding.tap(0).round.shownSpot(times = 0, asked = 0))
    }

    @Test
    fun `the next thing to touch is shown in the other games`() {
        val pictures = listOf("dog", "cat", "cow").map(::picture)
        assertEquals(1, ListenRound(Language.ENGLISH, pictures, heard = listOf(0)).shownSpot(3, 0))
        assertEquals(2, CountRound(Language.ENGLISH, "🦆", Words.numbers.take(3), listOf(0, 1)).shownSpot(3, 0))
        val cards = PairsRound(Language.ENGLISH, listOf("dog", "cat", "dog", "cat").map(::picture))
        assertEquals(0, cards.shownSpot(times = 0, asked = 0))
        assertEquals("the first time its partner too", 2, cards.tap(0).round.shownSpot(times = 0, asked = 0))
        assertNull("later it is for the child to remember", cards.tap(0).round.shownSpot(times = 3, asked = 0))
    }

    @Test
    fun `Mango asks again within ten seconds, then after longer silences, and then no more`() {
        val silences = Guide.ASKS_AFTER_MS
        assertTrue("$silences", silences.first() < 10_000)
        assertEquals(silences.sorted().distinct(), silences)
        assertTrue("Mango talks to an empty room: $silences", silences.size <= 3)
    }

    @Test
    fun `each game has a word to ask again with, and it is never the answer to a pair`() {
        fun said(round: Round) = round.asksAgain()?.word?.value
        val pictures = listOf("dog", "cat").map(::picture)
        assertEquals("train", said(finding))
        assertEquals("cat", said(ListenRound(Language.ENGLISH, pictures, heard = listOf(0))))
        val counting = CountRound(Language.ENGLISH, "🦆", Words.numbers.take(3), listOf(2))
        assertEquals(Words.numbers[1].id.value, said(counting))
        val cards = PairsRound(Language.ENGLISH, listOf("dog", "cat", "dog", "cat").map(::picture))
        assertNull(said(cards))
        assertEquals("the card that lies open", "cat", said(cards.tap(1).round))
    }

    @Test
    fun `a round that was played to its end is known a little better, and starting everything again forgets it`() {
        val round = ListenRound(Language.ENGLISH, listOf(picture("dog")), heard = listOf(0))
        val played = (1..5).fold(Progress()) { progress, day -> progress.played(round, Effort(), day.toLong()) }
        assertEquals(Guide.KNOWN, played.times(Act.HEAR))
        assertEquals(0, played.times(Act.FIND))
        assertEquals(played, HowItGoes.decode(HowItGoes.encode(HowItGoes().with(played))).of())
        assertEquals(0, played.without(StartAgain.OfEverything).times(Act.HEAR))
    }
}
