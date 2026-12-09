package com.dewijones92.totum.data.download

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AdjustableSlotsTest {

    private class Gate(val id: Int) {
        val release = CompletableDeferred<Unit>()
        var started = false
    }

    @Test
    fun `only as many run as the limit allows and the rest wait in order`() = runTest {
        val slots = AdjustableSlots(2)
        val gates = List(4) { Gate(it) }
        gates.forEach { gate ->
            backgroundScope.launch {
                slots.withSlot {
                    gate.started = true
                    gate.release.await()
                }
            }
            runCurrent()
        }

        assertEquals(listOf(true, true, false, false), gates.map { it.started })

        gates[0].release.complete(Unit)
        runCurrent()

        assertEquals("the oldest waiter goes next", listOf(true, true, true, false), gates.map { it.started })
    }

    @Test
    fun `lowering the limit never stops one that is running, it only holds back the next`() = runTest {
        val slots = AdjustableSlots(4)
        val gates = List(4) { Gate(it) }
        gates.forEach { gate ->
            backgroundScope.launch {
                slots.withSlot {
                    gate.started = true
                    gate.release.await()
                }
            }
        }
        runCurrent()
        assertTrue(gates.all { it.started })

        slots.limitTo(1)
        val late = Gate(9)
        backgroundScope.launch {
            slots.withSlot {
                late.started = true
                late.release.await()
            }
        }
        runCurrent()

        assertTrue("the four running are untouched", gates.all { it.started && !it.release.isCompleted })
        assertFalse("a fifth waits", late.started)

        gates[0].release.complete(Unit)
        gates[1].release.complete(Unit)
        gates[2].release.complete(Unit)
        runCurrent()
        assertFalse("three finished but one is still running at a limit of one", late.started)

        gates[3].release.complete(Unit)
        runCurrent()
        assertTrue(late.started)
    }

    @Test
    fun `raising the limit lets waiting ones start at once`() = runTest {
        val slots = AdjustableSlots(1)
        val gates = List(3) { Gate(it) }
        gates.forEach { gate ->
            backgroundScope.launch {
                slots.withSlot {
                    gate.started = true
                    gate.release.await()
                }
            }
            runCurrent()
        }
        assertEquals(listOf(true, false, false), gates.map { it.started })

        slots.limitTo(4)
        runCurrent()

        assertEquals(listOf(true, true, true), gates.map { it.started })
    }

    @Test
    fun `a waiter that is cancelled gives nothing away and does not block the others`() = runTest {
        val slots = AdjustableSlots(1)
        val first = Gate(0)
        val third = Gate(2)
        backgroundScope.launch { slots.withSlot { first.release.await() } }
        runCurrent()
        val second = backgroundScope.launch { slots.withSlot { error("must never run") } }
        runCurrent()
        backgroundScope.launch {
            slots.withSlot {
                third.started = true
                third.release.await()
            }
        }
        runCurrent()

        second.cancel()
        first.release.complete(Unit)
        runCurrent()

        assertTrue(third.started)
        assertEquals(1, slots.running)
    }

    @Test
    fun `a limit below one is held at one so downloads still move`() = runTest {
        val slots = AdjustableSlots(4)
        slots.limitTo(0)
        val gate = Gate(0)
        backgroundScope.launch {
            slots.withSlot {
                gate.started = true
                gate.release.await()
            }
        }
        runCurrent()

        assertTrue(gate.started)
        assertEquals(1, slots.limit)
    }
}
