package com.dewijones92.totum.playback

import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.playback.JumpsDuringRestarts.Jump
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class JumpsDuringRestartsTest {

    private val jumps = JumpsDuringRestarts()

    @Test
    fun `a jump counts only while its item is being started again`() {
        jumps.jumped(ITEM, 1_000)
        jumps.began(ITEM, "replay")
        assertNull("it was made before the place was taken", jumps.of(ITEM))

        jumps.jumped(ITEM, 2_000)
        assertEquals(Jump(2_000, "replay"), jumps.of(ITEM))

        jumps.ended(ITEM)
        assertNull("left behind for a later start", jumps.of(ITEM))
    }

    @Test
    fun `the last jump wins, and one before the start of the item is a jump to its start`() {
        jumps.began(ITEM, "replay")
        jumps.jumped(ITEM, 2_000)
        jumps.jumped(ITEM, -5)

        assertEquals(Jump(0, "replay"), jumps.of(ITEM))
    }

    @Test
    fun `a jump on another item is not one on this`() {
        jumps.began(ITEM, "replay")
        jumps.jumped(OTHER, 2_000)

        assertNull(jumps.of(ITEM))
        assertNull(jumps.of(OTHER))
    }

    @Test
    fun `a jump is kept until the last of several restarts has ended, under the name of the latest`() {
        jumps.began(ITEM, "recovery")
        jumps.jumped(ITEM, 2_000)
        jumps.began(ITEM, "replay")
        jumps.began(ITEM)
        jumps.ended(ITEM)
        jumps.ended(ITEM)
        assertEquals(Jump(2_000, "replay"), jumps.of(ITEM))

        jumps.ended(ITEM)
        assertNull(jumps.of(ITEM))
        jumps.ended(ITEM)
        jumps.began(ITEM, "replay")
        jumps.jumped(ITEM, 3_000)
        assertEquals("an end too many must not count against the next", Jump(3_000, "replay"), jumps.of(ITEM))
    }

    @Test
    fun `asking for the item afresh forgets what was jumped to, and a jump after that counts`() {
        jumps.began(ITEM, "replay")
        jumps.jumped(ITEM, 2_000)
        jumps.startedAfresh(ITEM)
        assertNull(jumps.of(ITEM))

        jumps.jumped(ITEM, 3_000)
        assertEquals(Jump(3_000, "replay"), jumps.of(ITEM))
    }

    @Test
    fun `a restart that breaks off leaves nothing behind`() = runTest {
        runCatching {
            jumps.during(ITEM, "replay") {
                jumps.jumped(ITEM, 2_000)
                error("no stream")
            }
        }

        assertNull(jumps.of(ITEM))
    }

    @Test
    fun `a start whose reads fail leaves no turn open for the jumps that follow`() = runTest {
        jumps.began(ITEM)
        runCatching { jumps.untilTheStart(ITEM) { error("the storage is busy") } }

        jumps.jumped(ITEM, 2_000)

        assertNull("an ordinary jump, long before the next restart", jumps.of(ITEM))
    }

    @Test
    fun `a start whose reads went well still knows a jump made after them`() = runTest {
        jumps.began(ITEM)
        assertEquals("read", jumps.untilTheStart(ITEM) { "read" })
        jumps.jumped(ITEM, 2_000)

        assertEquals(2_000L, jumps.of(ITEM)?.toMs)
        jumps.ended(ITEM)
        assertNull(jumps.of(ITEM))
    }

    @Test
    fun `a switch gives its place to what was restarting the item before it, and to nothing else`() = runTest {
        jumps.during(ITEM, "switch") {
            jumps.switchedAt(ITEM, 75_000)
            assertNull("the switch alone needs no jump", jumps.of(ITEM))
        }

        jumps.during(ITEM, "replay") {
            jumps.jumped(ITEM, 0)
            jumps.during(ITEM, "switch") {
                jumps.switchedAt(ITEM, 0)
                assertEquals("a place that is not known is none", Jump(0, "switch"), jumps.of(ITEM))
                jumps.switchedAt(ITEM, 75_000)
            }
            assertEquals("the replay goes on from there", Jump(75_000, "switch"), jumps.of(ITEM))
        }
        assertNull(jumps.of(ITEM))
    }

    @Test
    fun `the start goes to the jump and its line says what was taken, by what`() {
        val start = startAfter(Jump(87_000, "sound-only rescue"), placeTakenMs = 8, isLive = false, CHOSEN)

        assertEquals(87_000L, start.positionMs)
        assertEquals("jumped there during its sound-only rescue, which had taken the place 8ms", start.why)
    }

    @Test
    fun `a jump to the very start is not taken for the saved place`() {
        assertEquals(0L, startAfter(Jump(0, "replay"), placeTakenMs = 0, isLive = false, CHOSEN).positionMs)
    }

    @Test
    fun `without a jump, and for a live stream, the start stays as it was chosen`() {
        assertEquals(CHOSEN, startAfter(null, placeTakenMs = 8, isLive = false, CHOSEN))
        assertEquals(CHOSEN, startAfter(Jump(87_000, "replay"), placeTakenMs = 8, isLive = true, CHOSEN))
    }

    private companion object {
        val ITEM = MediaItemId("item")
        val OTHER = MediaItemId("other")
        val CHOSEN = StartChoice(1_234, "chosen")
    }
}
