package com.dewijones92.totum.kids

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class LevelsTest {
    private val graded = Game.entries - Game.LISTEN
    private val welsh = KidsSettings(languages = setOf(Language.WELSH))

    private class Child(settings: KidsSettings, seed: Int, var progress: Progress = Progress(), pairs: Int = 6) {
        val random = Random(seed)
        val rounds = Rounds(settings, random, progress = { progress }).apply { mostPairs = pairs }
        var effort = Effort()

        fun plays(game: Game, tap: (Round) -> Int): Round {
            var round = checkNotNull(rounds.next(game))
            effort = Effort()
            repeat(TAPS) {
                if (round.finished) {
                    progress = progress.played(round, effort, TODAY)
                    return round
                }
                val spot = tap(round)
                val now = round.tap(spot).round
                effort = effort.after(round, spot, now)
                round = now
            }
            error("not finished: $round")
        }

        fun knows(game: Game) = plays(game, ::theRightOne)

        fun taps(game: Game) = plays(game) { random.nextInt(spots(it)) }

        fun step(game: Game) = progress.step(game, Language.WELSH)
    }

    @Test
    fun `a child who knows the game climbs one level at a time to the last`() {
        graded.forEach { game ->
            val child = Child(welsh, seed = 1)
            val steps = List(14) { child.knows(game).let { _ -> child.step(game) } }
            steps.zipWithNext { before, after -> assertTrue("$game $steps", after == before || after == before.up()) }
            assertEquals("$game", Step.SIXTH, steps.last())
        }
    }

    @Test
    fun `the table says how many easy rounds a level takes`() {
        graded.forEach { game ->
            Step.entries.dropLast(1).forEach { step ->
                val skill = Skill.of(game, Language.WELSH)
                val old = Level(step = step, pennants = step, rounds = Ladder.QUICK_ROUNDS)
                val child = Child(welsh, seed = 2, progress = Progress(levels = mapOf(skill.key to old)))
                val needed = Ladder.rung(game, step)!!.easyInARow
                repeat(needed - 1) { child.knows(game) }
                assertEquals("$game not yet", step, child.step(game))
                child.knows(game)
                assertEquals("$game after $needed", step.up(), child.step(game))
            }
        }
    }

    @Test
    fun `in the first rounds one round without a second try is enough, where luck is rare`() {
        val child = Child(welsh, seed = 3)
        child.knows(Game.FIND)
        assertEquals(Step.SECOND, child.step(Game.FIND))
        listOf(Game.COUNT, Game.PAIRS).forEach {
            child.knows(it)
            assertEquals("$it is often right by luck at first", Step.FIRST, child.step(it))
        }
    }

    @Test
    fun `whoever only taps for fun does not climb by luck`() {
        graded.forEach { game ->
            val steps = (1..CHILDREN).flatMap { seed ->
                val child = Child(welsh, seed)
                List(ROUNDS) { child.step(game).also { child.taps(game) } }
            }
            val first = steps.count { it == Step.FIRST }.toDouble() / steps.size
            val high = steps.count { it >= Step.THIRD }.toDouble() / steps.size
            assertTrue("$game: $first of the rounds at the first level", first > 0.8)
            assertTrue("$game: $high of the rounds at the third or above", high < 0.03)
        }
    }

    @Test
    fun `a hard round goes down one, and the pennant stays`() {
        val find = Skill.of(Game.FIND, Language.WELSH)
        val child = Child(welsh, seed = 4, progress = Progress().set(find, Step.THIRD))
        child.plays(Game.FIND, ::theWrongOneFirst)
        assertEquals(Step.SECOND, child.step(Game.FIND))
        assertEquals(Step.THIRD, child.progress.level(find).pennants)
        repeat(3) { child.plays(Game.FIND, ::theWrongOneFirst) }
        assertEquals("there is nothing below the first", Step.FIRST, child.step(Game.FIND))
    }

    @Test
    fun `a held level stays through easy and hard rounds`() {
        val find = Skill.of(Game.FIND, Language.WELSH)
        val held = Progress().set(find, Step.SECOND).hold(find, true)
        val child = Child(welsh, seed = 5, progress = held)
        repeat(4) { child.knows(Game.FIND) }
        repeat(2) { child.plays(Game.FIND, ::theWrongOneFirst) }
        assertEquals(Step.SECOND, child.step(Game.FIND))
        child.progress = child.progress.hold(find, false)
        child.plays(Game.FIND, ::theWrongOneFirst)
        assertEquals("it moves by itself again", Step.FIRST, child.step(Game.FIND))
    }

    @Test
    fun `a round that was left or that changed its language moves nothing`() {
        val round = Rounds(welsh, Random(6)).next(Game.COUNT)!!
        assertEquals(Progress(), Progress().played(round, Effort(), TODAY))
        val done = Rounds(welsh, Random(6)).next(Game.LISTEN)!!.let {
            (0..5).fold(it) { now, at -> now.tap(at).round }
        }
        val both = Effort(languages = setOf(Language.WELSH, Language.ENGLISH))
        assertTrue(done.finished)
        assertEquals(Progress(), Progress().played(done, both, TODAY))
    }

    @Test
    fun `the cards follow the level, and the top levels ask among one kind`() {
        val sizes = Step.entries.associateWith { step ->
            val child = Child(welsh, seed = 7, progress = Progress().set(Skill.of(Game.FIND, Language.WELSH), step))
            val round = child.rounds.next(Game.FIND) as FindRound
            if (Ladder.rung(Game.FIND, step)!!.alike) {
                round.questions.forEach { question ->
                    val sets = question.choices(round.offered).map { it.word.set }.toSet()
                    assertEquals("$step ${question.target.word.id}", setOf(question.target.word.set), sets)
                }
            }
            round.choices.size
        }
        assertEquals(listOf(2, 3, 4, 4, 5, 6), sizes.values.toList())
    }

    @Test
    fun `five and six pairs are dealt only where they fit, and the sixth asks among one kind`() {
        val fourth = Progress().set(Skill.of(Game.PAIRS, Language.WELSH), Step.FOURTH)
        val fifth = Progress().set(Skill.of(Game.PAIRS, Language.WELSH), Step.FIFTH)
        val sixth = Progress().set(Skill.of(Game.PAIRS, Language.WELSH), Step.SIXTH)
        assertEquals(5, Child(welsh, 8, fourth).rounds.next(Game.PAIRS)!!.wagons)
        assertEquals(4, Child(welsh, 8, fourth, pairs = 4).rounds.next(Game.PAIRS)!!.wagons)
        assertEquals(6, Child(welsh, 8, fifth).rounds.next(Game.PAIRS)!!.wagons)
        assertEquals(4, Child(welsh, 8, fifth, pairs = 4).rounds.next(Game.PAIRS)!!.wagons)
        val alike = Child(welsh, 8, sixth).rounds.next(Game.PAIRS) as PairsRound
        assertEquals(6, alike.wagons)
        assertEquals(1, alike.words.map(Word::set).toSet().size)
        assertEquals(4, Child(welsh, 8, sixth, pairs = 4).rounds.next(Game.PAIRS)!!.wagons)
    }

    @Test
    fun `the top two counting levels deal two distinct groups that add up to the total`() {
        listOf(Step.FIFTH, Step.SIXTH).forEach { step ->
            val prog = Progress().set(Skill.of(Game.COUNT, Language.WELSH), step)
            val rung = Ladder.rung(Game.COUNT, step)!!
            repeat(12) { seed ->
                val round = Child(welsh, seed + 1, prog).rounds.next(Game.COUNT) as CountRound
                assertTrue("$step grouped", round.grouped)
                assertTrue("$step size ${round.wagons}", round.wagons in rung.sizes)
                assertTrue("$step firstGroup ${round.firstGroup}", round.firstGroup in 2..(round.wagons - 2))
                assertTrue("$step distinct things", round.secondThing != null && round.secondThing != round.thing)
                assertEquals(round.thing, round.thingAt(0))
                assertEquals(round.secondThing, round.thingAt(round.firstGroup))
                assertEquals(0, round.groupOf(0))
                assertEquals(1, round.groupOf(round.firstGroup))
            }
        }
    }

    @Test
    fun `two shaky rounds in a row gently step down one level`() {
        val find = Skill.of(Game.FIND, Language.WELSH)
        val start = Progress().set(find, Step.THIRD)
        val child = Child(welsh, seed = 14, progress = start)
        fun twoMisses(round: Round): Int {
            val f = round as FindRound
            val right = theRightOne(f)
            return if (f.found < 2 && !f.missed) (right + 1) % f.choices.size else right
        }
        child.plays(Game.FIND, ::twoMisses)
        assertEquals("one shaky round stays", Step.THIRD, child.step(Game.FIND))
        assertEquals(1, child.progress.level(find).stumbles)
        child.plays(Game.FIND, ::twoMisses)
        assertEquals("two shaky rounds step down", Step.SECOND, child.step(Game.FIND))
        assertEquals(0, child.progress.level(find).stumbles)
    }

    @Test
    fun `a level above the words that are left uses what there is and never climbs on it`() {
        val kept = setOf("dog", "train", "one", "two", "three")
        val few = welsh.copy(
            leftOut = Clips.all.filter { it.word.value !in kept }.map(Clip::key).toSet(),
        )
        graded.forEach { game ->
            Step.entries.forEach { step ->
                val skill = Skill.of(game, Language.WELSH)
                val child = Child(few, seed = 9, progress = Progress().set(skill, step))
                assertNotNull("$game at $step", child.rounds.next(game))
                repeat(3) { child.knows(game) }
                val room = Ladder.rung(game, step)!!.sizes.first <= if (game == Game.COUNT) 3 else 2
                if (!room) assertEquals("$game at $step", step, child.step(game))
            }
        }
    }

    @Test
    fun `hearing words opens more new ones and never goes down`() {
        val child = Child(welsh, seed = 10)
        val steps = List(60) { child.knows(Game.LISTEN).let { _ -> child.step(Game.LISTEN) } }
        assertEquals(steps.sorted(), steps)
        assertEquals(Step.SIXTH, steps.last())
    }

    @Test
    fun `hearing that is put back by hand stays there until new words are heard`() {
        val listen = Skill.of(Game.LISTEN, Language.WELSH)
        val all = Words.all.map { it.clip(Language.WELSH) }.toSet()
        val child = Child(welsh, seed = 11, progress = Progress().set(listen, Step.FOURTH).learnt(Effort(heard = all)))
        child.progress = child.progress.set(listen, Step.FIRST)
        repeat(5) { child.knows(Game.LISTEN) }
        assertEquals(Step.FIRST, child.step(Game.LISTEN))
    }

    @Test
    fun `a round of hearing has few new words among known ones`() {
        val known = Words.all.take(12).map { it.clip(Language.WELSH) }.toSet()
        val progress = Progress().learnt(Effort(heard = known))
        repeat(20) { seed ->
            val round = Child(welsh, seed, progress).rounds.next(Game.LISTEN) as ListenRound
            assertEquals(6, round.pictures.size)
            assertEquals(2, round.pictures.count { it.word.clip(Language.WELSH) !in known })
        }
    }

    @Test
    fun `a word to practise comes up far more often`() {
        val egg = Clip(WordId("egg"), Language.WELSH)
        fun asked(progress: Progress) = (1..200).count { seed ->
            val round = Rounds(welsh, Random(seed), progress = { progress }).next(Game.FIND) as FindRound
            round.questions.any { it.target.word.id == egg.word }
        }
        val before = asked(Progress())
        val after = asked(Progress().practising(egg, true))
        assertTrue("$before before, $after after", after > before * 2)
    }

    private companion object {
        const val TODAY = 20_000L
        const val TAPS = 5_000
        const val CHILDREN = 60
        const val ROUNDS = 40

        fun spots(round: Round): Int = when (round) {
            is ListenRound -> round.pictures.size
            is FindRound -> round.choices.size
            is CountRound -> round.numbers.size
            is PairsRound -> round.cards.size
        }

        fun theRightOne(round: Round): Int = when (round) {
            is ListenRound -> round.heard.size
            is FindRound -> round.choices.indexOf(round.questions[round.found].target)
            is CountRound -> round.counted.size
            is PairsRound -> round.turned.singleOrNull()?.let(round::partnerOf)
                ?: round.cards.indices.first { !round.faceUp(it) }
        }

        fun theWrongOneFirst(round: Round): Int {
            val right = theRightOne(round)
            return if ((round as FindRound).missed) right else (right + 1) % round.choices.size
        }
    }
}
