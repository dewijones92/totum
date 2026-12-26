package com.dewijones92.totum.kids

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class RoundsTest {
    private val everything = KidsSettings()

    private fun only(language: Language, vararg kept: String): KidsSettings = KidsSettings(
        languages = setOf(language),
        leftOut = Clips.all.filter { it.language == language && it.word.value !in kept }.map(Clip::key).toSet(),
    )

    private fun choosing(nth: Int) = object : Random() {
        override fun nextBits(bitCount: Int): Int = if (bitCount == Int.SIZE_BITS) nth * 2 else 0
    }

    @Test
    fun `a visit starts in whichever language is chosen, and then they take turns in their order`() {
        val turns = Language.entries + Language.entries + Language.entries
        Language.entries.forEachIndexed { nth, chosen ->
            val rounds = Rounds(everything, choosing(nth))
            val heard = List(6) { rounds.next(Game.LISTEN)!!.language }
            assertEquals("starting in $chosen", turns.drop(nth).take(6), heard)
        }
    }

    @Test
    fun `they take turns across different games too`() {
        val rounds = Rounds(everything, choosing(1))
        val heard = listOf(Game.FIND, Game.PAIRS, Game.COUNT).map { rounds.next(it)!!.language }
        assertEquals(listOf(Language.WELSH, Language.ENGLISH, Language.MANDARIN), heard)
    }

    @Test
    fun `every language that is on starts some visits, and one that is off never does`() {
        val on = setOf(Language.WELSH, Language.ENGLISH)
        fun starts(settings: KidsSettings) =
            (0 until ROUNDS).map { Rounds(settings, Random(it)).next(Game.LISTEN)!!.language }.toSet()
        assertEquals(Language.entries.toSet(), starts(everything))
        assertEquals(on, starts(everything.copy(languages = on)))
    }

    @Test
    fun `no two choices look alike`() {
        repeat(ROUNDS) { seed ->
            val round = Rounds(everything, Random(seed)).next(Game.FIND) as FindRound
            round.questions.forEach { question ->
                val looks = question.choices(FindRound.MOST).map { it.word.looksLike }
                assertEquals(looks.toString(), looks.distinct(), looks)
                assertTrue(question.target in question.choices(FindRound.FEWEST))
            }
        }
    }

    @Test
    fun `animals, vehicles and dinosaurs come up most`() {
        val sets = (0 until ROUNDS).flatMap { seed ->
            (Rounds(everything, Random(seed)).next(Game.LISTEN) as ListenRound).pictures.map { it.word.set }
        }
        assertTrue(sets.count { it in Rounds.FAVOURITES } > sets.size * 0.6)
        assertTrue("the other sets still come up", sets.any { it !in Rounds.FAVOURITES })
        assertFalse("a number is no picture", WordSet.NUMBERS in sets)
    }

    @Test
    fun `counting starts small, always starts at one and misses no number`() {
        repeat(ROUNDS) { seed ->
            val rounds = Rounds(everything, Random(seed))
            val counts = List(12) { (rounds.next(Game.COUNT) as CountRound).numbers }
            counts.forEach { assertEquals(Words.numbers.take(it.size), it) }
            assertTrue(counts.take(3).all { it.size in 3..5 })
        }
    }

    @Test
    fun `a number left out ends the counting before it`() {
        val settings = KidsSettings(languages = setOf(Language.WELSH)).leavingOut(clip("five", Language.WELSH), true)
        repeat(ROUNDS) { seed ->
            val rounds = Rounds(settings, Random(seed))
            repeat(8) { assertTrue((rounds.next(Game.COUNT) as CountRound).numbers.size in 3..4) }
        }
    }

    @Test
    fun `a language with too few numbers is passed over for counting only`() {
        val settings = everything.leavingOut(clip("two", Language.MANDARIN), true)
        val rounds = Rounds(settings, choosing(0))
        assertEquals(listOf(Language.WELSH, Language.ENGLISH), rounds.languages(Game.COUNT))
        assertEquals(Language.entries, rounds.languages(Game.LISTEN))
        assertEquals(Language.WELSH, rounds.next(Game.COUNT)!!.language)
    }

    @Test
    fun `two words are enough to play with`() {
        val rounds = Rounds(only(Language.ENGLISH, "dog", "train"), Random(1))
        assertEquals(listOf(Game.LISTEN, Game.FIND, Game.PAIRS), rounds.games)
        rounds.games.forEach { assertEquals("$it", 2, rounds.next(it)!!.wagons) }
    }

    @Test
    fun `with one word or none left there is no game, and nothing breaks`() {
        listOf(only(Language.ENGLISH), only(Language.ENGLISH, "dog"), KidsSettings(languages = emptySet())).forEach {
            val rounds = Rounds(it, Random(1))
            assertEquals(emptyList<Game>(), rounds.games)
            Game.entries.forEach { game -> assertNull(rounds.next(game)) }
        }
    }

    @Test
    fun `whatever is left out, every game offered can be played to its end`() {
        repeat(ROUNDS) { seed ->
            val random = Random(seed)
            val left = Clips.all.filter { random.nextInt(10) < seed % 10 }.map(Clip::key).toSet()
            val rounds = Rounds(KidsSettings(leftOut = left), random)
            rounds.games.forEach { game ->
                val said = playedToItsEnd(rounds.next(game)!!, random)
                assertTrue("seed $seed $game said a word that is left out", said.none { it.key in left })
                assertTrue("seed $seed $game said a clip there is not", Clips.all.containsAll(said))
            }
        }
    }

    @Test
    fun `a game switched off is not offered`() {
        assertEquals(Game.entries - Game.PAIRS, Rounds(everything.with(Game.PAIRS, on = false)).games)
    }

    @Test
    fun `pairs start with four cards and stop at eight`() {
        val rounds = Rounds(everything, Random(1))
        val sizes = List(8) { (rounds.next(Game.PAIRS) as PairsRound).cards.size }
        assertEquals(listOf(4, 4, 6, 6, 8, 8, 8, 8), sizes)
    }

    private fun playedToItsEnd(start: Round, random: Random): List<Clip> {
        var round = start
        val said = mutableListOf<Clip>()
        repeat(TAPS) {
            if (round.finished) return said
            said += listOfNotNull(round.prompt)
            val turn = round.tap(random.nextInt(MOST_SPOTS))
            said += turn.say
            round = turn.round
        }
        error("not finished after $TAPS taps: $round")
    }

    private fun clip(id: String, language: Language) = Clip(WordId(id), language)

    private companion object {
        const val ROUNDS = 100
        const val TAPS = 5_000
        const val MOST_SPOTS = 10
    }

    @Test
    fun `a game can be played with recordings alone`() {
        val none = only(Language.WELSH)
        assertEquals(emptyList<Game>(), Rounds(none).games)
        val recorded = listOf("dog", "train", "cat").map { Clip(WordId(it), Language.WELSH) }.toSet()
        val round = Rounds(none, Random(1), recorded).next(Game.LISTEN) as ListenRound
        assertEquals(recorded.map(Clip::word).toSet(), round.pictures.map { it.word.id }.toSet())
    }
}
