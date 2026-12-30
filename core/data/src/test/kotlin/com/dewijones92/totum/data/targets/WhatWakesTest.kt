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
}
