package com.dewijones92.totum.playback.cast

import com.dewijones92.totum.playback.cast.control.CastControl
import com.dewijones92.totum.playback.cast.control.CastReading
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class ConnectAttemptsTest {

    private class Tv(val name: String) : CastControl {
        val answer = CompletableDeferred<Boolean>()
        var released = false

        override var onEnded: (failed: Boolean) -> Unit = {}
        override var onLost: (reason: String) -> Unit = {}

        override suspend fun reachable(): Boolean = withContext(NonCancellable) { answer.await() }
        override fun release() {
            released = true
        }

        override fun load(url: String, contentType: String, title: String, startAtMs: Long, picture: Boolean) = Unit
        override fun pause(paused: Boolean) = Unit
        override fun seek(positionMs: Long) = Unit
        override fun volume(percent: Int) = Unit
        override fun volumePercent(): Int? = null
        override fun stop() = Unit
        override fun reading(): CastReading? = null
    }

    private val slow = Tv("Slow TV")
    private val quick = Tv("Quick TV")
    private val mainQueue = ArrayDeque<() -> Unit>()
    private val happened = mutableListOf<String>()

    private fun TestScope.attempts() = ConnectAttempts(backgroundScope) { mainQueue += it }

    private fun ConnectAttempts.begin(tv: Tv) = begin(
        tv.name,
        tv,
        onReached = { happened += "${tv.name} took over" },
        onFailed = { why -> happened += "${tv.name} failed: $why" },
    )

    private fun TestScope.runMain() {
        runCurrent()
        while (mainQueue.isNotEmpty()) {
            mainQueue.removeFirst()()
            runCurrent()
        }
    }

    @Test
    fun `a slow TV that answers after another was chosen does not take over`() = runTest {
        val attempts = attempts()
        attempts.begin(slow)
        runCurrent()
        attempts.begin(quick)
        quick.answer.complete(true)
        runMain()

        slow.answer.complete(true)
        runMain()

        assertEquals(listOf("Quick TV took over"), happened)
        assertTrue("the TV nobody wants any more keeps its connection", slow.released)
        assertFalse(quick.released)
    }

    @Test
    fun `a slow TV that fails after another was chosen does not report over it`() = runTest {
        val attempts = attempts()
        attempts.begin(slow)
        runCurrent()
        attempts.begin(quick)
        quick.answer.complete(true)
        runMain()

        slow.answer.complete(false)
        runMain()

        assertEquals(listOf("Quick TV took over"), happened)
        assertTrue(slow.released)
    }

    @Test
    fun `a TV that answers after a disconnect does not take over`() = runTest {
        val attempts = attempts()
        attempts.begin(slow)
        runCurrent()

        attempts.abandon("user disconnected")
        slow.answer.complete(true)
        runMain()

        assertEquals(emptyList<String>(), happened)
        assertTrue(slow.released)
    }

    @Test
    fun `a disconnect made while the switch is already queued still wins`() = runTest {
        val attempts = attempts()
        attempts.begin(slow)
        slow.answer.complete(true)
        runCurrent()
        assertEquals("the switch waits for the main thread", 1, mainQueue.size)

        attempts.abandon("user disconnected")
        runMain()

        assertEquals(emptyList<String>(), happened)
        assertTrue(slow.released)
    }

    @Test
    fun `another TV chosen while the switch is already queued still wins`() = runTest {
        val attempts = attempts()
        attempts.begin(slow)
        slow.answer.complete(true)
        runCurrent()
        assertEquals("the switch waits for the main thread", 1, mainQueue.size)

        attempts.begin(quick)
        quick.answer.complete(true)
        runMain()

        assertEquals(listOf("Quick TV took over"), happened)
        assertTrue(slow.released)
    }

    @Test
    fun `a TV still wanted that cannot be reached says so and is let go`() = runTest {
        val attempts = attempts()
        attempts.begin(slow)
        slow.answer.complete(false)
        runMain()

        assertEquals(listOf("Slow TV failed: could not reach Slow TV"), happened)
        assertTrue(slow.released)
    }

    @Test
    fun `a TV that has not answered after half a minute says so once, and a later answer changes nothing`() = runTest {
        val attempts = attempts()
        attempts.begin(slow)
        advanceTimeBy(29_000)
        runMain()
        assertEquals("a slow TV still has time", emptyList<String>(), happened)

        advanceTimeBy(2_000)
        runMain()
        slow.answer.complete(true)
        runMain()

        assertEquals(
            listOf("Slow TV failed: it did not answer within 30 seconds. Tap it to try again."),
            happened,
        )
        assertTrue(slow.released)
    }

    @Test
    fun `a TV that did answer is not given up half a minute later`() = runTest {
        val attempts = attempts()
        attempts.begin(quick)
        quick.answer.complete(true)
        runMain()

        advanceTimeBy(60_000)
        runMain()

        assertEquals(listOf("Quick TV took over"), happened)
        assertFalse(quick.released)
    }
}
