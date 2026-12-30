package com.dewijones92.totum.kids

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RideTest {
    private val placesByRail = Stop.entries - Stop.PARTY

    private fun ride(to: Stop, rides: Int, before: Boolean = false) = checkNotNull(
        Ride.of(Voyage(train = to, rides = rides, stickers = if (before) setOf(to) else emptySet())),
    )

    @Test
    fun `the way to the party is flown, and every other place has its ride`() {
        assertNull(Ride.of(Voyage(train = Stop.PARTY)))
        placesByRail.forEach { assertEquals(it, ride(it, rides = 0).to) }
    }

    @Test
    fun `the very first ride has a sleeper to toot at, a lake and a friend who waits`() {
        val first = ride(Stop.PATCH, rides = 0).meets.map(Met::what)
        assertEquals(listOf(OnTheWay.SLEEPER, OnTheWay.WATER, OnTheWay.HALT), first)
    }

    @Test
    fun `eighty rides long no two have the same things in the same order`() {
        val ways = List(size = 80) { rides -> ride(Stop.PATCH, rides).meets.map(Met::what) }
        assertEquals(ways.size, ways.toSet().size)
        ways.zipWithNext().forEach { (one, next) -> assertNotEquals("$one then $next", one.first(), next.first()) }
    }

    @Test
    fun `a way that is known already is shorter`() {
        val known = ride(Stop.DIG, rides = 3, before = true)
        val fresh = ride(Stop.DIG, rides = 3)
        assertEquals(2, known.meets.size)
        assertEquals(3, fresh.meets.size)
        assertTrue(known.long < fresh.long)
    }

    @Test
    fun `the train never has to stop twice without rolling in between, and stops at least once on a new way`() {
        repeat(80) { rides ->
            val stops = ride(Stop.WASH, rides).meets.map { it.what.stopsTheTrain }
            assertTrue(stops.zipWithNext().none { (one, next) -> one && next })
            assertTrue(stops.any { it })
            assertTrue(ride(Stop.WASH, rides, before = true).meets.map { it.what.stopsTheTrain } != listOf(true, true))
        }
    }

    @Test
    fun `a friend never waits inside the tunnel`() {
        val gaps = List(size = 80) { ride(Stop.PATCH, it).meets.zipWithNext() }.flatten()
        val (afterTheTunnel, others) = gaps.partition { (one, next) ->
            one.what == OnTheWay.TUNNEL && next.what == OnTheWay.HALT
        }
        val apart = { (one, next): Pair<Met, Met> -> next.at - one.at }
        assertTrue(afterTheTunnel.isNotEmpty())
        assertTrue(afterTheTunnel.minOf(apart) > others.maxOf(apart) + 0.5f)
    }

    @Test
    fun `whoever is met can be drawn and named in all three languages`() {
        for (to in placesByRail) {
            for (rides in 0..40) {
                ride(to, rides).meets.forEach { met ->
                    val word = Words[met.who.word]
                    assertTrue(met.who.drawn in word.pictures)
                    Language.entries.forEach { assertTrue(word.writtenIn(it).isNotBlank()) }
                }
            }
        }
    }

    @Test
    fun `every kind of meeting comes by within a few rides, and not always with the same friend`() {
        val met = List(size = 12) { ride(Stop.PIANO, it).meets }.flatten()
        assertEquals(OnTheWay.entries.toSet(), met.map(Met::what).toSet())
        val sleepers = List(size = 40) { ride(Stop.PIANO, it).meets }.flatten().filter { it.what == OnTheWay.SLEEPER }
        assertTrue(sleepers.map(Met::who).toSet().size > 1)
    }
}
