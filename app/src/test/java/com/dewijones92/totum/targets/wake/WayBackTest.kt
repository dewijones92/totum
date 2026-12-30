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
        override fun lookLater(woken: Woken) {
            planned += woken.id
        }

        override fun notNeeded(id: String) {
            planned -= id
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
    fun `something that plays there ends it, and the later look with it`() {
        wokenAndAwake()

        wayBack.seen(listOf(on.copy(playing = true)))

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
