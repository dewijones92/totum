package com.dewijones92.totum.data.network

import com.dewijones92.totum.data.download.ControllableConnectivity
import com.dewijones92.totum.data.download.Signal
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class OneLookForEveryListenerTest {

    private val wifi = LinkObservation(online = true, metered = false, downstreamKbps = 90_000)
    private val mobile = LinkObservation(online = true, metered = true, downstreamKbps = 20_000)

    private val callback = ControllableConnectivity()
    private var link = wifi
    private var broken = false
    private var looks = 0

    private fun TestScope.health() = JudgedNetworkHealth(
        connectivity = callback,
        look = {
            looks++
            check(!broken) { "the system refused" }
            link
        },
        scope = backgroundScope,
        clockMs = { testScheduler.currentTime },
        recheckMs = RECHECK_MS,
    )

    private fun TestScope.listen(health: NetworkHealth, into: MutableList<Boolean> = mutableListOf()): Job =
        backgroundScope.launch { health.changes().collect { into += it.metered } }.also { runCurrent() }

    private fun TestScope.looksInAnHour(): Int {
        val before = looks
        advanceTimeBy(HOUR_MS)
        runCurrent()
        return looks - before
    }

    @Test
    fun `five listeners cost the looks of one`() = runTest {
        val health = health()
        repeat(5) { listen(health) }

        assertEquals("one first look each, and one when the system's callback answers", 6, looks)
        assertEquals(240, looksInAnHour())
    }

    @Test
    fun `a re-check for each listener, as it was before, costs five times as much`() = runTest {
        repeat(5) { listen(health()) }

        assertEquals(1_200, looksInAnHour())
    }

    @Test
    fun `a move from Wi-Fi to mobile data reaches every listener at once with one look`() = runTest {
        val health = health()
        val heard = List(5) { mutableListOf<Boolean>().also { listen(health, it) } }
        advanceTimeBy(1_000)
        val before = looks

        link = mobile
        callback.set(Signal(online = true, metered = true))
        runCurrent()

        assertEquals(List(5) { listOf(false, true) }, heard)
        assertEquals(1, looks - before)
    }

    @Test
    fun `a change the callback missed is found by the shared re-check`() = runTest {
        val heard = mutableListOf<Boolean>()
        listen(health(), heard)

        link = mobile
        advanceTimeBy(RECHECK_MS + 1)

        assertEquals(listOf(false, true), heard)
    }

    @Test
    fun `a new listener is told what a fresh look says, never what the others were last told`() = runTest {
        val health = health()
        val first = mutableListOf<Boolean>()
        val late = mutableListOf<Boolean>()
        listen(health, first)

        link = mobile
        listen(health, late)
        assertEquals(listOf(true), late)
        assertEquals(listOf(false), first)

        link = wifi
        advanceTimeBy(RECHECK_MS + 1)
        assertEquals("back on Wi-Fi before the others ever heard of mobile", listOf(true, false), late)
        assertEquals(listOf(false), first)
    }

    @Test
    fun `nobody listening means no looks, and the next listener starts with a fresh one`() = runTest {
        val health = health()
        assertEquals("nobody has listened yet", 0, looksInAnHour())
        val both = List(2) { listen(health) }

        both[0].cancel()
        assertEquals("one still listens", 240, looksInAnHour())
        both[1].cancel()
        runCurrent()
        assertEquals("nobody listens", 0, looksInAnHour())

        link = mobile
        val heard = mutableListOf<Boolean>()
        listen(health, heard)
        assertEquals(listOf(true), heard)
        assertEquals(240, looksInAnHour())
    }

    @Test
    fun `a listener that is busy does not hold up the others`() = runTest {
        val health = health()
        backgroundScope.launch { health.changes().collect { awaitCancellation() } }
        val heard = mutableListOf<Boolean>()
        listen(health, heard)

        repeat(20) { turn ->
            link = if (turn % 2 == 0) mobile else wifi
            callback.set(Signal(online = true, metered = link.metered))
            runCurrent()
        }

        assertEquals(21, heard.size)
        assertEquals(false, heard.last())
    }

    @Test
    fun `a look the system refuses ends for nobody, and the looks start again`() = runTest {
        val heard = mutableListOf<Boolean>()
        listen(health(), heard)

        broken = true
        advanceTimeBy(RECHECK_MS + 1)
        broken = false
        link = mobile
        advanceTimeBy(RECHECK_MS + 1)

        assertEquals(listOf(false, true), heard)
    }

    @Test
    fun `asking for now is a fresh look every time`() = runTest {
        val health = health()
        listen(health)

        link = mobile
        assertEquals(true, health.now().metered)
        link = wifi
        assertEquals(false, health.now().metered)
    }

    private companion object {
        const val RECHECK_MS = 15_000L
        const val HOUR_MS = 3_600_000L
    }
}
