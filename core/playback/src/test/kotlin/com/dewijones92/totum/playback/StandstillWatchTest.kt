package com.dewijones92.totum.playback

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

@OptIn(ExperimentalCoroutinesApi::class)
class StandstillWatchTest {

    private var playing = false
    private var bytes = 0L
    private val watch = StandstillWatch(limitMs = 15_000, checkMs = 1_000) { playing }

    @Test
    fun `work that never moves is given up after the limit, and stopped`() = runTest {
        var stopped = false

        val result = watch.run<Unit>({ bytes }) {
            try {
                awaitCancellation()
            } finally {
                stopped = true
            }
        }

        assertNull(result)
        assertTrue(stopped)
        assertEquals(15_000L, currentTime)
    }

    @Test
    fun `slow work whose bytes keep arriving is waited for`() = runTest {
        val result = watch.run({ bytes }) {
            repeat(10) {
                delay(10_000)
                bytes++
            }
            "done"
        }

        assertEquals("done", result)
    }

    @Test
    fun `work behind a playing item is waited for, and given up only once it is paused`() = runTest {
        playing = true
        launch {
            delay(600_000)
            playing = false
        }

        assertNull(watch.run<Unit>({ bytes }) { awaitCancellation() })

        assertTrue("given up at $currentTime", currentTime in 614_000L..616_000L)
    }

    @Test
    fun `how long nothing has moved is told every check, also behind a playing item, and starts again when it moves`() =
        runTest {
            playing = true
            val told = mutableListOf<Long>()
            val telling = StandstillWatch(limitMs = 15_000, checkMs = 1_000, still = told::add) { playing }

            telling.run({ bytes }) {
                delay(3_500)
                bytes++
                delay(2_000)
            }

            assertEquals(listOf(1_000L, 2_000L, 3_000L, 1_000L), told)
        }

    @Test
    fun `a failure is passed on as it is`() = runTest {
        val failure = runCatching { watch.run<Unit>({ bytes }) { throw IOException("refused") } }.exceptionOrNull()

        assertEquals("refused", failure?.message)
        assertTrue(failure is IOException)
    }

    @Test
    fun `cancelling the download stops the work`() = runTest {
        var stopped = false
        val download = launch {
            watch.run<Unit>({ bytes }) {
                try {
                    awaitCancellation()
                } finally {
                    stopped = true
                }
            }
        }
        runCurrent()
        advanceTimeBy(2_000)

        download.cancel()
        runCurrent()

        assertTrue(stopped)
    }
}
