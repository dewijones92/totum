package com.dewijones92.totum.kids

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DriveTest {
    private val ride = checkNotNull(Ride.of(Voyage()))
    private val nobody = Met(OnTheWay.SLEEPER, Passenger.Ours("🐮", WordId("cow")), at = 1f)
    private val water = Met(OnTheWay.WATER, Passenger.Ours("🦆", WordId("duck")), at = 1f)

    private class Driven(val drive: Drive, val seconds: Float)

    private fun driven(
        from: Drive = Drive(ride),
        most: Float = 120f,
        held: (Drive) -> Boolean = { false },
        touches: (Drive, Int) -> Boolean = { _, _ -> false },
    ): Driven {
        var drive = from
        var frame = 0
        while (!drive.arrived && frame * FRAME < most) {
            if (touches(drive, frame)) drive = drive.touched()
            drive = drive.after(FRAME, held(drive))
            frame++
        }
        return Driven(drive, frame * FRAME)
    }

    @Test
    fun `a held finger drives the whole way`() {
        val whole = driven(held = { true })
        assertTrue(whole.drive.arrived)
        assertTrue("${whole.seconds} s", whole.seconds in 15f..28f)
    }

    @Test
    fun `a child who only taps gets there too`() {
        val whole = driven(touches = { _, frame -> frame % 60 == 0 })
        assertTrue(whole.drive.arrived)
        assertTrue("${whole.seconds} s", whole.seconds < 40f)
    }

    @Test
    fun `on the open track it rolls on by itself, and only a sleeper or a friend is waited for`() {
        val waits = driven()
        assertTrue(waits.drive.waits)
        assertEquals(OnTheWay.SLEEPER, waits.drive.next?.what)
        val whole = driven(touches = { drive, _ -> drive.waits })
        assertTrue(whole.drive.arrived)
        assertTrue("${whole.seconds} s", whole.seconds < 60f)
    }

    @Test
    fun `it stops in front of a sleeper, never past it`() {
        var drive = Drive(Ride(Stop.PATCH, listOf(nobody)), speed = Drive.FASTEST)
        repeat(1_000) { drive = drive.after(0.1f, held = false).also { now -> assertTrue(now.at <= nobody.at) } }
        assertTrue(drive.stands)
        assertEquals(0f, drive.speed)
    }

    @Test
    fun `a touch while it stands wakes the sleeper, and the train goes on after a moment`() {
        val stands = Drive(Ride(Stop.PATCH, listOf(nobody)), at = 1f)
        val called = stands.touched().after(FRAME, held = false)
        assertTrue(called.stands)
        assertFalse(called.waits)
        assertEquals(1, called.after(Drive.LEAST_STAND, held = false).met)
    }

    @Test
    fun `a hand that just stays on the screen wakes the sleeper as well`() {
        val stands = Drive(Ride(Stop.PATCH, listOf(nobody)), at = 1f)
        assertEquals(0, stands.after(Drive.HOLDS_ON / 2, held = true).met)
        assertEquals(1, stands.after(Drive.HOLDS_ON, held = true).met)
    }

    @Test
    fun `however much it is pushed it never races`() {
        var drive = Drive(ride)
        repeat(50) { drive = drive.touched() }
        assertEquals(Drive.FASTEST, drive.speed)
    }

    @Test
    fun `a lake is passed without a stop`() {
        val whole = driven(Drive(Ride(Stop.PATCH, listOf(water))))
        assertTrue(whole.drive.arrived)
        assertEquals(1, whole.drive.met)
    }

    @Test
    fun `one call drives on to the next thing, for a child who cannot see the train`() {
        val called = driven(Drive(ride).calledOn())
        assertTrue(called.drive.waits)
        assertTrue(called.seconds >= 1f)
        val stopsAt = driven(Drive(ride).calledOn(), most = 8f).drive
        assertEquals(ride.meets.first().at, stopsAt.at)
        assertTrue(stopsAt.calledOn().after(Drive.LEAST_STAND, held = false).met == 1)
    }

    @Test
    fun `without animations each touch leaps to the next thing and the last one arrives`() {
        val leaps = generateSequence(Drive(ride)) { if (it.arrived) null else it.leapt() }.toList()
        assertTrue(leaps.last().arrived)
        assertEquals(listOf(0, 0, 1, 1, 2, 3), leaps.map(Drive::met).take(6))
        assertTrue("${leaps.size} leaps", leaps.size <= 8)
        assertTrue(leaps.filter(Drive::stands).all(Drive::waits))
    }

    private companion object {
        const val FRAME = 1f / 60
    }
}
