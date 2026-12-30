package com.dewijones92.totum.playback.cast.tv

import org.junit.Assert.assertEquals
import org.junit.Test

class TvVisitTest {
    private val visit = TvVisit(beganMs = NOW)

    @Test
    fun `it is open until 6 quiet hours or 24 hours in all, whichever comes first`() {
        assertEquals(false, visit.isOver(NOW + 6 * HOUR - 1))
        assertEquals(true, visit.isOver(NOW + 6 * HOUR))
        val used = visit.usedAt(NOW + 23 * HOUR)
        assertEquals(false, used.isOver(NOW + 24 * HOUR - 1))
        assertEquals(true, used.isOver(NOW + 24 * HOUR))
        assertEquals(TvStay.Visit(NOW + 24 * HOUR), used.stay)
    }

    @Test
    fun `a clock that went back opens nothing and forgets nothing`() {
        assertEquals("a small difference is no matter", false, visit.isTooEarly(NOW - 2 * HOUR))
        assertEquals(true, visit.isTooEarly(NOW - 2 * HOUR - 1))
        assertEquals(false, visit.isOver(NOW - 1_000 * HOUR))
        assertEquals("nor does it count as used earlier", visit, visit.usedAt(NOW - HOUR))
    }

    @Test
    fun `only the word mine is mine, and a phone that says nothing did not ask`() {
        assertEquals(StayChoice.MINE, StayChoice.of("mine"))
        listOf("visit", "Mine", "", "a word of later").forEach { assertEquals(it, StayChoice.VISIT, StayChoice.of(it)) }
        assertEquals(null, StayChoice.of(null))
    }

    @Test
    fun `the phone forgets a visited TV and its place after 24 hours, and no other`() {
        var now = NOW
        val tvs = PairedTvsInMemory("phone-1", "A phone") { now }
        listOf("visited" to StayChoice.VISIT, "mine" to StayChoice.MINE, "not-asked" to null).forEach { (id, choice) ->
            tvs.keep(id, "a secret", choice)
            tvs.remember(RememberedTv(id, id, "192.0.2.7", 8766))
        }

        now += 24 * HOUR - 1
        assertEquals("a secret", tvs.secretFor("visited"))
        now += 1

        assertEquals(setOf("mine", "not-asked"), tvs.remembered().map { it.id }.toSet())
        assertEquals(null, tvs.secretFor("visited"))
        assertEquals(TvStay.Mine, tvs.stayOf("mine"))
        assertEquals(null, tvs.stayOf("not-asked"))
    }

    private companion object {
        const val HOUR = 3_600_000L
        const val NOW = 10_000 * HOUR
    }
}
