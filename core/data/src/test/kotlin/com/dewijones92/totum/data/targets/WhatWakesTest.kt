package com.dewijones92.totum.data.targets

import com.dewijones92.totum.data.backup.BackupItem
import com.dewijones92.totum.data.queue.QueueEdit
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WhatWakesTest {

    private val tv = Target("tv", "The TV", TargetKind.TV)
    private val item = BackupItem("a", "feed", "A talk", contentKind = "PODCAST_EPISODE", playbackType = "DIRECT")
    private val loaded = TargetState(tv, entries = listOf(TargetEntry(item)), at = 0)

    @Test
    fun `an action that starts or wakes needs the device on, and one that only changes something does not`() {
        val needing = TargetAction.entries.filter { TargetControl(it).needsTheDeviceOn }

        assertEquals(
            listOf(
                TargetAction.PLAY,
                TargetAction.NEXT,
                TargetAction.PREVIOUS,
                TargetAction.JUMP,
                TargetAction.WAKE,
            ),
            needing,
        )
    }

    @Test
    fun `an edit needs the device on only when it starts an item`() {
        val starts = QueueEdit.PlayInstead("a")
        val moves = QueueEdit.SetOrder(listOf("a"))

        assertTrue(TargetControl(TargetAction.EDIT, edit = starts).needsTheDeviceOn)
        assertFalse(TargetControl(TargetAction.EDIT, edit = moves).needsTheDeviceOn)
    }

    @Test
    fun `items queued behind something loaded wake nothing, and in an empty or ended queue they start`() {
        fun needs(mode: QueueMode, state: TargetState) =
            TargetQueueRequest(listOf(item), mode).needsTheDeviceOn(state)

        listOf(QueueMode.PLAY, QueueMode.REPLACE).forEach { assertTrue("$it", needs(it, loaded)) }
        listOf(QueueMode.NEXT, QueueMode.END).forEach {
            assertFalse("$it behind a loaded item", needs(it, loaded))
            assertTrue("$it in an empty queue", needs(it, TargetState(tv)))
            assertTrue("$it after the last item ended", needs(it, loaded.copy(ranOut = true)))
        }
    }

    @Test
    fun `what would wake is the device itself, or the TV behind it, or nothing`() {
        assertEquals("The TV", loaded.copy(power = TargetPower.ASLEEP).wouldWake)
        assertEquals("The big TV", loaded.copy(alsoWakes = "The big TV").wouldWake)
        assertNull(loaded.wouldWake)
        assertNull(loaded.copy(power = TargetPower.WAKING).wouldWake)
        assertNull("switched on by hand", loaded.copy(power = TargetPower.ASLEEP, switchedOnByHand = true).wouldWake)
    }

    @Test
    fun `a device of our own wakes nothing, whatever it says of itself`() {
        val tablet = loaded.copy(target = Target("tablet", "The tablet", TargetKind.OWN_DEVICE))

        assertNull(tablet.copy(power = TargetPower.ASLEEP).wouldWake)
        assertNull(tablet.copy(alsoWakes = "The big TV").wouldWake)
    }

    @Test
    fun `a device that plays is not woken by the next item, whatever its power was read as`() {
        assertNull(loaded.copy(playing = true, alsoWakes = "The big TV").wouldWake)
        assertNull(loaded.copy(playing = true, power = TargetPower.ASLEEP).wouldWake)
    }

    @Test
    fun `a TV and the sticks on it are one screen, and a speaker is not on it`() {
        val stick = TargetState(Target("stick", "The stick", TargetKind.TV), shownOn = "tv")
        val speaker = TargetState(Target("bar", "The bar", TargetKind.SPEAKER), playing = true)
        fun playing(id: String, vararg states: TargetState) =
            (states.toList() + speaker).playingOnTheScreenOf(id).map { it.target.id }

        assertEquals(emptyList<String>(), playing("tv", loaded, stick))
        assertEquals(listOf("stick"), playing("tv", loaded, stick.copy(playing = true)))
        assertEquals(listOf("tv"), playing("stick", loaded.copy(playing = true), stick))
        val notSaid = stick.copy(playing = true, shownOn = null)
        assertEquals("a Pi that does not say so", emptyList<String>(), playing("tv", loaded, notSaid))
        assertEquals(listOf("bar"), playing("bar", loaded, stick))
    }

    @Test
    fun `a device offers its switch off unless it is known to sleep, in a menu and beside its chip alike`() {
        TargetPower.entries.forEach { power ->
            val state = loaded.copy(power = power, canSwitchOff = true)
            assertEquals("$power", power != TargetPower.ASLEEP, state.offersSwitchOff)
            assertEquals("$power", state.offersSwitchOff, PlayOnOption(tv, power, canSwitchOff = true).offersSwitchOff)
        }
        assertFalse(loaded.offersSwitchOff)
    }
}
