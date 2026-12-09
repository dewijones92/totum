package com.dewijones92.totum.data.targets

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TargetPlayTrackerTest {

    private val tracker = TargetPlayTracker("test")

    private fun ids(noted: TargetPlaysNoted) = noted.began.map { it.item.item.id.value }

    @Test
    fun `the first whole read only learns what is already playing and records nothing`() {
        val noted = tracker.noteWholeRead(listOf(stateOn(lgTv, "a", playing = true)), "opened")

        assertTrue(noted.seeding)
        assertTrue(noted.began.isEmpty())
    }

    @Test
    fun `what was playing at the first read is not a new play at the second`() {
        tracker.noteWholeRead(listOf(stateOn(lgTv, "a", playing = true)), "opened")

        val second = tracker.noteWholeRead(listOf(stateOn(lgTv, "a", playing = true)), "again")

        assertFalse(second.seeding)
        assertTrue(second.began.isEmpty())
    }

    @Test
    fun `a different item taking over after the first read is a play on that device`() {
        tracker.noteWholeRead(listOf(stateOn(lgTv, "a", playing = true)), "opened")

        val second = tracker.noteWholeRead(listOf(stateOn(lgTv, "b", playing = true)), "again")

        assertEquals(listOf("b"), ids(second))
        assertEquals(lgTv, second.began.single().target)
    }

    @Test
    fun `an answer to a queue request is not a whole read and does not seed`() {
        val noted = tracker.noteOne(stateOn(lgTv, "a", playing = true))

        assertFalse(noted.seeding)
        assertEquals(listOf("a"), ids(noted))
    }

    @Test
    fun `an answer for one device leaves what the others were playing alone`() {
        tracker.noteWholeRead(emptyList(), "opened")
        tracker.noteWholeRead(
            listOf(stateOn(lgTv, "a", playing = true), stateOn(soundbar, "b", playing = true)),
            "watching",
        )

        val answer = tracker.noteOne(stateOn(lgTv, "a", playing = true))
        val soundbarAgain = tracker.noteWholeRead(
            listOf(stateOn(lgTv, "a", playing = true), stateOn(soundbar, "b", playing = true)),
            "watching",
        )

        assertTrue(answer.began.isEmpty())
        assertTrue(soundbarAgain.began.isEmpty())
    }

    @Test
    fun `an item that played to its end and is then played again is a play again`() {
        tracker.noteWholeRead(emptyList(), "opened")
        tracker.noteWholeRead(listOf(stateOn(lgTv, "a", playing = true)), "watching")
        tracker.noteWholeRead(
            listOf(stateOn(lgTv, "a", playing = false).copy(positionMs = LENGTH_MS, durationMs = LENGTH_MS)),
            "watching",
        )

        val again = tracker.noteWholeRead(listOf(stateOn(lgTv, "a", playing = true)), "watching")

        assertEquals("the replay of a finished item was not journaled", listOf("a"), ids(again))
    }

    @Test
    fun `an item paused part of the way and resumed is not a new play`() {
        tracker.noteWholeRead(emptyList(), "opened")
        tracker.noteWholeRead(listOf(stateOn(lgTv, "a", playing = true)), "watching")
        tracker.noteWholeRead(
            listOf(stateOn(lgTv, "a", playing = false).copy(positionMs = LENGTH_MS / 2, durationMs = LENGTH_MS)),
            "watching",
        )

        val resumed = tracker.noteWholeRead(listOf(stateOn(lgTv, "a", playing = true)), "watching")

        assertTrue(resumed.began.isEmpty())
    }

    @Test
    fun `a device that emptied and then plays the same item again is a play again`() {
        tracker.noteWholeRead(emptyList(), "opened")
        tracker.noteWholeRead(listOf(stateOn(lgTv, "a", playing = true)), "watching")
        tracker.noteWholeRead(listOf(stateOn(lgTv, null, playing = false)), "watching")

        val again = tracker.noteWholeRead(listOf(stateOn(lgTv, "a", playing = true)), "watching")

        assertEquals(listOf("a"), ids(again))
    }

    private companion object {
        const val LENGTH_MS = 600_000L
    }
}
