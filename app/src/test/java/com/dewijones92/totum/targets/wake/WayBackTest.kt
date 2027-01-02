package com.dewijones92.totum.targets.wake

import com.dewijones92.totum.data.targets.Target
import com.dewijones92.totum.data.targets.TargetKind
import com.dewijones92.totum.data.targets.TargetPower
import com.dewijones92.totum.data.targets.TargetState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WayBackTest {

    private val later = object : LaterLook {
        val planned = mutableSetOf<String>()
        val cleared = mutableListOf<String>()
        override fun lookLater(woken: Woken) {
            planned += woken.id
        }

        override fun notNeeded(id: String) {
            planned -= id
            clearNotice(id)
        }

        override fun clearNotice(id: String) {
            cleared += id
        }
    }
    private var now = 0L
    private val wayBack = WayBack(later) { now }

    private val asleep = TargetState(
        Target("tv", "The TV", TargetKind.TV),
        power = TargetPower.ASLEEP,
        canSwitchOff = true,
    )
    private val on = asleep.copy(power = TargetPower.ON)

    private fun offeredWith(chosen: String?) = wayBack.woken.value.count { it.offersTheWayBack(chosen) } == 1

    private fun wokenAndAwake(fromAway: Boolean = true) {
        wayBack.sent(asleep, fromAway)
        now += 5_000
        wayBack.seen(listOf(on))
    }

    @Test
    fun `it is offered for ten minutes, and then the later look stands`() {
        wokenAndAwake()
        now = WayBack.SHOWN_FOR_MS
        wayBack.seen(listOf(on))
        assertTrue(offeredWith("tv"))

        now++
        wayBack.seen(listOf(on))

        assertFalse(offeredWith("tv"))
        assertEquals(setOf("tv"), later.planned)
    }

    @Test
    fun `something that plays there ends it, and the later look stands, as it may stop again soon`() {
        wokenAndAwake()

        wayBack.seen(listOf(on.copy(playing = true)))

        assertFalse(offeredWith(null))
        assertEquals(setOf("tv"), later.planned)
    }

    @Test
    fun `what plays on a stick shown on it plays there too`() {
        val stick = TargetState(Target("stick", "The stick", TargetKind.TV), playing = true, shownOn = "tv")
        wokenAndAwake()

        wayBack.seen(listOf(on, stick))

        assertFalse(offeredWith(null))
    }

    @Test
    fun `woken for something that is starting it is not offered on its own page yet, and is when that failed`() {
        wayBack.sent(asleep, fromAway = true)
        wayBack.seen(listOf(on.copy(starting = true)))
        assertFalse(offeredWith("tv"))
        assertTrue("somebody who left it can take it back all the time", offeredWith(null))

        wayBack.seen(listOf(on))

        assertTrue(offeredWith("tv"))
        assertEquals(setOf("tv"), later.planned)
    }

    @Test
    fun `a notice that outlived its way back goes with a switch off in the app`() {
        wokenAndAwake()
        now = WayBack.SHOWN_FOR_MS + 1
        wayBack.seen(listOf(on))
        assertEquals(emptyList<String>(), later.cleared)

        wayBack.switchedOff("tv")

        assertEquals(listOf("tv"), later.cleared)
    }

    @Test
    fun `a notice goes once when the device sleeps or something plays there, also in a new process`() {
        listOf(asleep, on.copy(playing = true)).forEach { untrue ->
            later.cleared.clear()
            val newProcess = WayBack(later) { now }

            repeat(2) { newProcess.seen(listOf(untrue)) }
            assertEquals(listOf("tv"), later.cleared)

            newProcess.seen(listOf(on))
            assertEquals("still true, so it stays", listOf("tv"), later.cleared)
        }
    }

    @Test
    fun `a notice that it was left on as something played goes too once the device sleeps`() {
        wayBack.seen(listOf(on.copy(playing = true)))
        later.cleared.clear()

        wayBack.seen(listOf(asleep))

        assertEquals(listOf("tv"), later.cleared)
    }

    @Test
    fun `the notice about a stick goes when the TV behind it was switched off`() {
        wayBack.seen(listOf(on))
        assertEquals(emptyList<String>(), later.cleared)

        wayBack.seen(listOf(on.copy(alsoWakes = "The TV")))

        assertEquals(listOf("tv"), later.cleared)
    }

    @Test
    fun `something that starts and fails leaves the notice, and something that then plays does not`() {
        listOf(on, on.copy(starting = true), on).forEach { wayBack.seen(listOf(it)) }
        assertEquals(emptyList<String>(), later.cleared)

        listOf(on.copy(starting = true), on.copy(playing = true)).forEach { wayBack.seen(listOf(it)) }

        assertEquals(listOf("tv"), later.cleared)
    }

    @Test
    fun `what was refused is forgotten, and a wake sent again is not a new one`() {
        assertTrue(wayBack.sent(asleep, fromAway = true))
        assertFalse(wayBack.sent(asleep, fromAway = true))

        wayBack.refused("tv")

        assertFalse(offeredWith(null))
        assertEquals(emptySet<String>(), later.planned)
    }

    @Test
    fun `asleep again, however that came about, ends it`() {
        wokenAndAwake()

        wayBack.seen(listOf(asleep))

        assertFalse(offeredWith(null))
        assertEquals(emptySet<String>(), later.planned)
    }

    @Test
    fun `it still reads as asleep for a while after a wake, which ends nothing until it plainly did not come on`() {
        wayBack.sent(asleep, fromAway = true)
        now = WayBack.COMES_ON_WITHIN_MS
        wayBack.seen(listOf(asleep))
        assertTrue(offeredWith(null))

        now++
        wayBack.seen(listOf(asleep))

        assertFalse(offeredWith(null))
        assertEquals(emptySet<String>(), later.planned)
    }

    @Test
    fun `Leave it on takes the offer and the later look away`() {
        wokenAndAwake()

        wayBack.putAway("tv")

        assertFalse(offeredWith(null))
        assertEquals(emptySet<String>(), later.planned)
    }

    @Test
    fun `woken from home there is a way back and no later look`() {
        wokenAndAwake(fromAway = false)

        assertTrue(offeredWith("tv"))
        assertEquals(emptySet<String>(), later.planned)
    }

    @Test
    fun `a device that cannot be switched off is never offered`() {
        wayBack.sent(asleep.copy(canSwitchOff = false), fromAway = true)
        wayBack.seen(listOf(on.copy(canSwitchOff = false)))

        assertFalse(offeredWith(null))
        assertEquals(emptySet<String>(), later.planned)
    }

    @Test
    fun `a stick is awake only when the TV behind it is`() {
        val stick = on.copy(alsoWakes = "The TV")
        wayBack.sent(stick, fromAway = true)
        wayBack.seen(listOf(stick))
        assertFalse(wayBack.woken.value.single().awake)

        wayBack.seen(listOf(on))

        assertTrue(wayBack.woken.value.single().awake)
    }
}
