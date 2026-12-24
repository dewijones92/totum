package com.dewijones92.totum.diagnostics

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class BuildRoomTest {

    private var clock = 1_000_000L
    private val holds = mutableListOf<Long>()
    private var cleared = 0

    private inner class Memory(
        private val available: () -> Long = { 600 },
        private val afterClearing: () -> Unit = {},
    ) : BuildMemory {
        var heap = 62L

        override fun heapBytes(): Long = heap * MB
        override fun nativeBytes(): Long = 0
        override fun allocatedBytes(): Long = 0
        override fun phone(): PhoneMemory = PhoneMemory(available() * MB, 216 * MB)
        override fun processorNanos(): Long = 0
        override fun clearRubbish() {
            cleared++
            afterClearing()
        }
    }

    private fun room(meter: BuildMeter) = BuildRoom(BuildFor.A_TAP, meter, now = { clock }, hold = {
        holds += it
        clock += it
    })

    @Test
    fun `when memory hovers at the floor the build ends, with one clearing in five seconds at most`() {
        var looks = 0
        val meter = BuildMeter(Memory(available = { if (looks++ % 3 == 0) 50 else 60 }))
        val room = room(meter)
        val began = clock
        var rows = 0

        repeat(5_000) {
            clock += 2
            meter.sample()
            room.check {}
            rows++
        }

        assertEquals(5_000, rows)
        assertTrue("stood still ${holds.size} times", holds.size > 1_000)
        val most = (clock - began) / 5_000 + 1
        assertTrue("cleared $cleared times, $most at most", cleared in 1..most.toInt())
    }

    @Test
    fun `rubbish that is back within five seconds makes the build stand still until it may clear again`() {
        lateinit var memory: Memory
        memory = Memory(afterClearing = { memory.heap = 90 })
        val meter = BuildMeter(memory)
        val room = room(meter)

        repeat(2) {
            memory.heap = 300
            meter.sample()
            room.check {}
        }

        assertEquals(2, cleared)
        assertEquals(5_000L, holds.sum())
    }

    @Test
    fun `a phone low again soon after a clearing is cleared again while the build stands still, not given up on`() {
        var available = 27L
        val meter = BuildMeter(Memory(available = { available }, afterClearing = { available = 60 }))
        val room = room(meter)
        room.check {}
        clock += 2_000
        available = 50
        meter.sample()

        room.check {}

        assertEquals(2, cleared)
        assertEquals(3_000L, holds.sum())
    }

    @Test
    fun `what is still too much after a clearing is not rubbish, and the build is stopped at once`() {
        val memory = Memory()
        val meter = BuildMeter(memory)
        memory.heap = 756
        meter.sample()

        assertThrows(BuildGrewTooBig::class.java) { room(meter).check {} }

        assertEquals(1, cleared)
        assertEquals(emptyList<Long>(), holds)
    }

    private companion object {
        const val MB = 1024L * 1024L
    }
}
