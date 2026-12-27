package com.dewijones92.totum.kids

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RoundTest {
    private val dog = picture("dog")
    private val train = picture("train")
    private val egg = picture("egg")

    @Test
    fun `listening says each picture and fills a wagon the first time only`() {
        val start = ListenRound(Language.WELSH, listOf(dog, train))
        val once = start.tap(0)
        assertEquals(listOf(clip("dog")), once.say)
        assertEquals(listOf(dog.drawn), once.round.aboard)

        val again = once.round.tap(0)
        assertEquals("it is said again", listOf(clip("dog")), again.say)
        assertEquals(once.round, again.round)
        assertFalse(again.round.finished)
        assertTrue(again.round.tap(1).round.finished)
    }

    @Test
    fun `a wrong tap says what was tapped, then the prompt again, and takes nothing away`() {
        val start = FindRound(Language.WELSH, listOf(Question(dog, listOf(train, egg), place = 0)))
        val wrong = start.tap(1)
        assertEquals(listOf(clip("train"), clip("dog")), wrong.say)
        assertEquals(start.aboard, wrong.round.aboard)
        assertEquals(start.choices, (wrong.round as FindRound).choices)
        assertEquals(start.question, wrong.round.question)
    }

    @Test
    fun `finding it says it, then asks for the next one`() {
        val start = FindRound(
            Language.WELSH,
            listOf(Question(dog, listOf(train, egg), place = 0), Question(egg, listOf(dog, train), place = 0)),
        )
        val right = start.tap(0)
        assertEquals(listOf(clip("dog"), clip("egg")), right.say)
        val done = right.round.tap(0)
        assertEquals("nothing is asked at the end", listOf(clip("egg")), done.say)
        assertTrue(done.round.finished)
    }

    @Test
    fun `the number of choices stays for the whole round`() {
        val others = listOf(train, egg, picture("milk"))
        var round: Round = FindRound(Language.WELSH, List(3) { Question(dog, others, place = 0) }, offered = 3)
        listOf(0, 1, 0).forEach {
            assertEquals(3, (round as FindRound).choices.size)
            round = round.tap(it).round
        }
        assertEquals(3, (round as FindRound).choices.size)
    }

    @Test
    fun `the one to find is always among the choices, wherever its place`() {
        val others = listOf("train", "egg", "milk", "cat", "bus").map(::picture)
        repeat(60) { place ->
            val question = Question(dog, others, place)
            (FindRound.FEWEST..FindRound.MOST).forEach { count ->
                val choices = question.choices(count)
                assertEquals(count, choices.size)
                assertEquals(1, choices.count { it == dog })
            }
        }
    }

    @Test
    fun `two misses on the same find question unlock the gentle hint, and finding resets misses`() {
        val start = FindRound(
            Language.WELSH,
            listOf(Question(dog, listOf(train, egg), place = 0), Question(egg, listOf(dog, train), place = 1)),
            offered = 3,
        )
        assertFalse(start.hintReady)
        assertEquals(0, start.targetSpot)
        val firstMiss = start.tap(1).round as FindRound
        assertEquals(1, firstMiss.misses)
        assertFalse(firstMiss.hintReady)
        val secondMiss = firstMiss.tap(2).round as FindRound
        assertEquals(2, secondMiss.misses)
        assertTrue(secondMiss.hintReady)
        val found = secondMiss.tap(0).round as FindRound
        assertEquals(0, found.misses)
        assertFalse(found.hintReady)
        assertEquals(1, found.targetSpot)
    }

    @Test
    fun `grouped counting boards each item's own picture on the train`() {
        val start = CountRound(Language.WELSH, "🦕", Words.numbers.take(4), secondThing = "🦆", firstGroup = 2)
        assertTrue(start.grouped)
        val after = listOf(0, 3, 1, 2).fold(start) { round, spot -> round.tap(spot).round as CountRound }
        assertTrue(after.finished)
        assertEquals(listOf("🦕", "🦆", "🦕", "🦆"), after.aboard)
    }

    @Test
    fun `counting goes up by one whichever is touched, and the last number is said twice`() {
        var round: Round = CountRound(Language.WELSH, "🦆", Words.numbers.take(3))
        val said = listOf(2, 0, 0, 1).map { spot -> round.tap(spot).also { round = it.round }.say }
        assertEquals(
            listOf(listOf(clip("one")), listOf(clip("two")), listOf(clip("two")), listOf(clip("three"), clip("three"))),
            said,
        )
        assertTrue(round.finished)
        assertEquals(listOf("🦆", "🦆", "🦆"), round.aboard)
    }

    @Test
    fun `two cards that differ stay up until the next touch`() {
        var round = PairsRound(Language.WELSH, listOf(dog, train, dog, train))
        fun tap(spot: Int) = round.tap(spot).also { round = it.round as PairsRound }.say
        assertEquals(listOf(clip("dog")), tap(0))
        assertEquals(listOf(clip("train")), tap(1))
        assertEquals(listOf(true, true, false, false), round.cards.indices.map(round::faceUp))
        tap(2)
        assertEquals(listOf(false, false, true, false), round.cards.indices.map(round::faceUp))
        tap(0)
        assertEquals(listOf(dog.drawn), round.aboard)
        assertEquals("a card face up is only said again", listOf(clip("dog")), tap(0))
        tap(1)
        tap(3)
        assertTrue(round.finished)
    }

    @Test
    fun `each game says whether it was right, something else or neither`() {
        fun picks(start: Round, vararg spots: Int): List<Pick> {
            var round = start
            return spots.map { spot -> round.tap(spot).also { round = it.round }.pick }
        }
        val find = FindRound(Language.WELSH, listOf(Question(dog, listOf(train), place = 0)))
        assertEquals(listOf(Pick.SOMETHING_ELSE, Pick.SOMETHING_ELSE, Pick.RIGHT), picks(find, 1, 1, 0))
        val pairs = PairsRound(Language.WELSH, listOf(dog, train, dog, train))
        assertEquals(
            listOf(Pick.NEITHER, Pick.NEITHER, Pick.SOMETHING_ELSE, Pick.NEITHER, Pick.RIGHT, Pick.NEITHER),
            picks(pairs, 0, 0, 1, 2, 0, 0),
        )
        val listen = ListenRound(Language.WELSH, listOf(dog, train))
        assertEquals(listOf(Pick.RIGHT, Pick.NEITHER), picks(listen, 0, 0))
        val count = CountRound(Language.WELSH, "🦆", Words.numbers.take(3))
        assertEquals(listOf(Pick.RIGHT, Pick.NEITHER), picks(count, 0, 0))
    }

    @Test
    fun `a tap where nothing is does nothing`() {
        listOf(
            ListenRound(Language.WELSH, listOf(dog)),
            FindRound(Language.WELSH, listOf(Question(dog, listOf(train), place = 0))),
            CountRound(Language.WELSH, "🦆", Words.numbers.take(3)),
            PairsRound(Language.WELSH, listOf(dog, dog)),
        ).forEach { assertEquals(Turn(it, emptyList()), it.tap(99)) }
    }

    private fun picture(id: String) = Words[WordId(id)].let { Picture(it, it.pictures.first()) }

    private fun clip(id: String) = Clip(WordId(id), Language.WELSH)
}
