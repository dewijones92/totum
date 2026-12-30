package com.dewijones92.totum.kids

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class GrowingTest {
    private val all = Language.entries.toSet()
    private val growing = Stop.entries.filter { it.grows != null }

    private inner class Child(var progress: Progress = Progress()) {
        fun step(of: Movement) = progress.size(of, all).step

        fun plays(stop: Stop, vararg what: InPlace): Step {
            progress = progress.entering(stop, all)
            val size = progress.sizeIn(stop, all)
            what.forEach { progress = progress.during(stop, it, all) }
            progress = progress.finished(stop, all)
            return size
        }

        fun rounds(many: Int, what: (Stop) -> Array<InPlace>): Map<Movement, List<Step>> {
            val met = Movement.entries.associateWith { mutableListOf(step(it)) }
            repeat(many) {
                growing.forEach { stop ->
                    plays(stop, *what(stop))
                    met.getValue(checkNotNull(stop.grows)).add(step(checkNotNull(stop.grows)))
                }
            }
            return met
        }
    }

    private fun isGradual(met: Map<Movement, List<Step>>) = met.forEach { (movement, steps) ->
        steps.zipWithNext { before, after ->
            assertTrue("$movement $steps", after in setOf(before.down(), before, before.up()))
        }
    }

    private val alone = arrayOf(InPlace.TOUCH)
    private val helped = arrayOf(InPlace.TOUCH, InPlace.HELP)
    private val oftenWrong = arrayOf(InPlace.MISS, InPlace.MISS, InPlace.MISS)

    @Test
    fun `nineteen places grow, and every kind of movement has one that does`() {
        assertEquals(19, growing.size)
        assertEquals(Movement.entries.toSet(), growing.mapNotNull { it.grows }.toSet())
    }

    @Test
    fun `ten rounds of a child who does well reach the top step by step and stay there`() {
        val met = Child().rounds(10) { alone }
        isGradual(met)
        met.forEach { (movement, steps) ->
            steps.zipWithNext { before, after -> assertTrue("$movement went down: $steps", after >= before) }
        }
        assertEquals(setOf(Step.SIXTH), met.values.map { it.last() }.toSet())
    }

    @Test
    fun `ten rounds of a child who struggles go to the smallest and stay there`() {
        val high = Movement.entries.fold(Progress()) { so, movement -> so.resize(movement, Step.THIRD, all) }
        val met = Child(high).rounds(10) { if (it.ordinal % 2 == 0) helped else oftenWrong }
        isGradual(met)
        assertEquals(setOf(Step.FIRST), met.values.map { it.last() }.toSet())
        assertEquals(Step.FIRST, met.getValue(Movement.DRAG)[2])
    }

    @Test
    fun `ten rounds of a child who changes grow, shrink at once, and grow again`() {
        val child = Child()
        isGradual(child.rounds(4) { alone })
        val high = child.step(Movement.DRAG)
        assertEquals(Step.SIXTH, high)
        child.plays(Stop.BRIDGE, *helped)
        assertEquals(high.down(), child.step(Movement.DRAG))
        isGradual(child.rounds(2) { helped })
        assertEquals(Step.FIRST, child.step(Movement.DRAG))
        isGradual(child.rounds(4) { alone })
        assertEquals(Step.SIXTH, child.step(Movement.DRAG))
        assertEquals("one line in a round, two for a step", Step.THIRD, child.step(Movement.DRAW))
    }

    @Test
    fun `ten rounds of a child who touches everything do not grow`() {
        val random = Random(3)
        val met = Child().rounds(10) { Array(random.nextInt(3, 9)) { InPlace.MISS } }
        assertEquals(setOf(Step.FIRST), met.values.flatten().toSet())
    }

    @Test
    fun `ten rounds of a child who walked away change nothing at all`() {
        val before = Child().apply {
            plays(Stop.BRIDGE, *alone)
            progress = progress.resize(Movement.WIPE, Step.FOURTH, all)
        }.progress
        val child = Child(before)
        child.rounds(10) { arrayOf(InPlace.HELP, InPlace.HELP, InPlace.HELP) }
        assertEquals(before, child.progress)
        child.plays(Stop.BOATS, *alone)
        assertEquals("the time alone before it was lost", Step.SECOND, child.step(Movement.DRAG))
    }

    @Test
    fun `it goes up after two times alone in a row, and one slip is still alone`() {
        val child = Child()
        child.plays(Stop.BRIDGE, *alone)
        assertEquals(Step.FIRST, child.step(Movement.DRAG))
        child.plays(Stop.BOATS, InPlace.TOUCH, InPlace.MISS)
        assertEquals(Step.SECOND, child.step(Movement.DRAG))
        child.plays(Stop.TOWER, *alone)
        child.plays(Stop.FEED, InPlace.MISS, InPlace.MISS)
        assertEquals("two misses move nothing", Step.SECOND, child.step(Movement.DRAG))
        child.plays(Stop.STALL, *alone)
        assertEquals("the two times begin again after them", Step.SECOND, child.step(Movement.DRAG))
        child.plays(Stop.RINGS, *alone)
        assertEquals(Step.THIRD, child.step(Movement.DRAG))
    }

    @Test
    fun `it goes down at once, before the place is finished, and only once for a place`() {
        val child = Child(Progress().resize(Movement.DRAG, Step.FIFTH, all).entering(Stop.BOATS, all))
        helped.forEach { child.progress = child.progress.during(Stop.BOATS, it, all) }
        assertEquals(Step.FOURTH, child.step(Movement.DRAG))
        (helped + oftenWrong).forEach { child.progress = child.progress.during(Stop.BOATS, it, all) }
        assertEquals(Step.FOURTH, child.step(Movement.DRAG))
        assertEquals("what was begun changed its size", Step.FIFTH, child.progress.sizeIn(Stop.BOATS, all))
        child.progress = child.progress.finished(Stop.BOATS, all)
        assertEquals(Step.FOURTH, child.step(Movement.DRAG))
        assertEquals(Step.FOURTH, child.progress.sizeIn(Stop.BOATS, all))
    }

    @Test
    fun `help that came before the first touch takes nothing, and such a place is not a time alone`() {
        val child = Child(Progress().resize(Movement.DRAG, Step.THIRD, all))
        child.plays(Stop.BRIDGE, *alone)
        child.plays(Stop.BOATS, InPlace.HELP, InPlace.TOUCH)
        assertEquals(Step.THIRD, child.step(Movement.DRAG))
        child.plays(Stop.TOWER, *alone)
        assertEquals("the time alone before it was lost", Step.FOURTH, child.step(Movement.DRAG))
    }

    @Test
    fun `a place that was begun has its size also after the app was closed`() {
        val begun = Progress().resize(Movement.TOUCH, Step.FOURTH, all).entering(Stop.PIANO, all)
        val moved = begun.during(Stop.PIANO, InPlace.TOUCH, all).during(Stop.PIANO, InPlace.HELP, all)
        val opened = HowItGoes.decode(HowItGoes.encode(HowItGoes().with(moved))).of()
        assertEquals(moved, opened)
        assertEquals(Step.FOURTH, opened.entering(Stop.PIANO, all).sizeIn(Stop.PIANO, all))
        assertEquals("the stars are the next place", Step.THIRD, opened.sizeIn(Stop.STARS, all))
    }

    @Test
    fun `a hold wins over every rule`() {
        val begun = Progress().resize(Movement.DRAG, Step.SECOND, all).entering(Stop.TOWER, all)
        val held = begun.resize(Movement.DRAG, Step.FOURTH, all).holdSize(Movement.DRAG, held = true, all)
        assertEquals("also over a place that was begun", Step.FOURTH, held.sizeIn(Stop.TOWER, all))
        val child = Child(held)
        listOf(alone, helped, oftenWrong).forEach { what ->
            val met = child.rounds(3) { what }
            assertEquals(setOf(Step.FOURTH), met.getValue(Movement.DRAG).toSet())
        }
        child.progress = child.progress.holdSize(Movement.DRAG, held = false, all)
        child.plays(Stop.BOATS, *helped)
        assertEquals("it moves by itself again", Step.THIRD, child.step(Movement.DRAG))
    }

    @Test
    fun `each kind of movement moves alone, and places of one size move none`() {
        val child = Child()
        repeat(4) { child.plays(Stop.DIG, *alone) }
        assertEquals(Step.THIRD, child.step(Movement.WIPE))
        assertEquals(setOf(Step.FIRST), (Movement.entries - Movement.WIPE).map(child::step).toSet())
        val before = child.progress
        listOf(Stop.BAKERY, Stop.PATCH, Stop.EGG, Stop.PARTY).forEach { child.plays(it, *alone) }
        assertEquals(before, child.progress)
    }

    @Test
    fun `until a movement has a size of its own it starts where the games stand, in the least known language`() {
        val games = Language.entries.fold(Progress()) { so, language ->
            so.set(Skill.of(Game.COUNT, language), if (language == Language.WELSH) Step.SECOND else Step.FIFTH)
        }
        assertEquals(Step.SECOND, games.size(Movement.TOUCH, all).step)
        assertEquals(Step.FIFTH, games.size(Movement.TOUCH, setOf(Language.ENGLISH)).step)
        assertEquals(Step.FIRST, games.size(Movement.DRAG, all).step)
        assertEquals(Step.FIRST, games.size(Movement.TOUCH, emptySet()).step)
        val own = Child(games).apply { plays(Stop.PIANO, *helped) }
        val later = own.progress.set(Skill.of(Game.COUNT, Language.WELSH), Step.SIXTH)
        assertEquals("a game still moves it", Step.FIRST, later.size(Movement.TOUCH, all).step)
    }

    @Test
    fun `starting the journey again forgets what was begun, and everything takes the sizes away`() {
        val some = Progress().resize(Movement.DRAG, Step.THIRD, all).holdSize(Movement.DRAG, true, all)
            .entering(Stop.BRIDGE, all)
        val journey = some.without(StartAgain.OfTheJourney)
        assertNull(journey.begun[Stop.BRIDGE])
        assertEquals(some.sizes, journey.sizes)
        val everything = some.without(StartAgain.OfEverything)
        assertTrue(everything.begun.isEmpty())
        assertFalse(everything.size(Movement.DRAG, all).held)
        assertEquals(some, some.without(StartAgain.OfGame(Game.FIND)))
    }
}
