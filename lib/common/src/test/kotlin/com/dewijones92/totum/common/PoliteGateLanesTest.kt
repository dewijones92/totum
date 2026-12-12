package com.dewijones92.totum.common

import kotlinx.coroutines.cancelChildren
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.atomic.AtomicInteger

class PoliteGateLanesTest {

    private fun TestScope.gate(perSecond: Double = 2.0, burst: Int = 10) =
        PoliteGate(maxInFlight = 4, perSecond = perSecond, burst = burst, now = { currentTime })

    private fun TestScope.startSweep(gate: PoliteGate, finished: AtomicInteger, workers: Int = 6) {
        repeat(workers) {
            launch(PoliteGate.background()) {
                while (true) {
                    gate.passing("channel feed") { delay(300) }
                    finished.incrementAndGet()
                }
            }
        }
    }

    @Test
    fun `a tap that arrives in the middle of a long background sweep is served at once`() = runTest {
        val gate = gate()
        val finished = AtomicInteger()
        startSweep(gate, finished)
        advanceTimeBy(60_000)
        runCurrent()

        val askedAt = currentTime
        var servedAfterMs = -1L
        launch(PoliteGate.interactive()) {
            gate.passing("browse") { servedAfterMs = currentTime - askedAt }
        }
        advanceTimeBy(5_000)
        runCurrent()

        coroutineContext.cancelChildren()
        assertTrue("the tap was never served", servedAfterMs >= 0)
        assertTrue("the tap waited ${servedAfterMs}ms behind the sweep", servedAfterMs <= 100)
    }

    @Test
    fun `a page load of the normal lane is also served at once in the middle of a sweep`() = runTest {
        val gate = gate()
        startSweep(gate, AtomicInteger())
        advanceTimeBy(60_000)
        runCurrent()

        val askedAt = currentTime
        var servedAfterMs = -1L
        launch { gate.passing("artist page") { servedAfterMs = currentTime - askedAt } }
        advanceTimeBy(5_000)
        runCurrent()

        coroutineContext.cancelChildren()
        assertTrue("the page waited ${servedAfterMs}ms behind the sweep", servedAfterMs in 0..100)
    }

    @Test
    fun `the sweep itself still runs at the steady rate of two a second`() = runTest {
        val gate = gate()
        val finished = AtomicInteger()
        startSweep(gate, finished)
        advanceTimeBy(60_000)
        runCurrent()

        coroutineContext.cancelChildren()
        assertTrue("only ${finished.get()} calls in a minute", finished.get() in 110..135)
    }

    @Test
    fun `a gate whose burst is smaller than the tokens kept for taps still lets background calls through`() = runTest {
        val gate = gate(perSecond = 2.0, burst = 1)
        var done = 0
        launch(PoliteGate.background()) { repeat(4) { gate.passing("sweep") { done++ } } }
        advanceTimeBy(10_000)
        runCurrent()

        assertEquals(4, done)
    }

    @Test
    fun `a background call is held while only the tokens kept for taps are left, and diagnostics count it`() = runTest {
        val gate = gate(perSecond = 2.0, burst = 5)
        repeat(2) { gate.passing("two taps") {} }
        var servedAt = -1L
        launch(PoliteGate.background()) { gate.passing("sweep") { servedAt = currentTime } }
        advanceTimeBy(5_000)
        runCurrent()

        assertTrue("the background call was served at $servedAt, with the taps' tokens untouched", servedAt >= 500)
        assertEquals("1", gate.diagnostics().getValue("polite.backgroundHeldForTaps"))
    }

    @Test
    fun `the lane a call is on can be read`() = runTest {
        assertFalse(PoliteGate.onBackgroundLane())
        withContext(PoliteGate.background()) { assertTrue(PoliteGate.onBackgroundLane()) }
        withContext(PoliteGate.interactive()) { assertFalse(PoliteGate.onBackgroundLane()) }
        assertFalse(PoliteGate.onBackgroundLane())
    }
}
