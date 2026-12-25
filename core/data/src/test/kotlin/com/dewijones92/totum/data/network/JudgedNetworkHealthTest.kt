package com.dewijones92.totum.data.network

import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.data.download.ControllableConnectivity
import com.dewijones92.totum.data.download.Signal
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class JudgedNetworkHealthTest {

    private var kbps: Int? = 20_000

    private fun TestScope.health(connectivity: ControllableConnectivity = ControllableConnectivity()) =
        JudgedNetworkHealth(
            connectivity = connectivity,
            look = { connectivity.now().let { LinkObservation(it.online, it.metered, kbps) } },
            scope = backgroundScope,
            clockMs = { testScheduler.currentTime },
            recheckMs = 15_000,
        )

    @Test
    fun `it reports the connection's own metered answer`() = runTest {
        val onMobile = health(ControllableConnectivity(Signal(online = true, metered = true)))

        assertEquals(LinkHealth(LinkQuality.GOOD, metered = true), onMobile.now())
    }

    @Test
    fun `no connection is none, and online is false`() = runTest {
        val offline = health(ControllableConnectivity(Signal(online = false, metered = true)))

        assertEquals(LinkQuality.NONE, offline.now().quality)
        assertFalse(offline.now().online)
    }

    @Test
    fun `a low estimate from the system makes it weak`() = runTest {
        kbps = 700

        assertEquals(LinkQuality.WEAK, health().now().quality)
    }

    @Test
    fun `the estimate counts for nothing while offline`() = runTest {
        kbps = 700
        val offline = health(ControllableConnectivity(Signal(online = false, metered = false)))

        assertEquals(LinkQuality.NONE, offline.now().quality)
    }

    @Test
    fun `two reported troubles make a fine looking link weak, and the change is announced`() = runTest {
        val health = health()
        val seen = mutableListOf<LinkQuality>()
        val watching = launch { health.changes().collect { seen += it.quality } }
        runCurrent()

        health.noteTrouble(LinkTrouble.PLAYBACK_STALL)
        runCurrent()
        health.noteTrouble(LinkTrouble.STREAM_UNREACHABLE)
        runCurrent()

        assertEquals(listOf(LinkQuality.GOOD, LinkQuality.WEAK), seen)
        watching.cancel()
    }

    @Test
    fun `weak returns to good by itself once it has been quiet, with nothing else happening`() = runTest {
        val health = health()
        val seen = mutableListOf<LinkQuality>()
        val watching = launch { health.changes().collect { seen += it.quality } }
        runCurrent()
        health.noteTrouble(LinkTrouble.PLAYBACK_STALL)
        health.noteTrouble(LinkTrouble.PLAYBACK_STALL)
        runCurrent()

        advanceTimeBy(LinkJudge.TROUBLE_WINDOW_MS + LinkJudge.CALM_FOR_MS + 2 * JudgedNetworkHealth.RECHECK_MS)
        runCurrent()

        assertEquals(listOf(LinkQuality.GOOD, LinkQuality.WEAK, LinkQuality.GOOD), seen)
        watching.cancel()
    }

    @Test
    fun `losing and regaining the connection is announced`() = runTest {
        val connectivity = ControllableConnectivity()
        val health = health(connectivity)
        val seen = mutableListOf<LinkQuality>()
        val watching = launch { health.changes().collect { seen += it.quality } }
        runCurrent()

        connectivity.goOffline()
        runCurrent()
        connectivity.comeBack()
        runCurrent()

        assertEquals(listOf(LinkQuality.GOOD, LinkQuality.NONE, LinkQuality.GOOD), seen)
        watching.cancel()
    }

    @Test
    fun `a change of quality is logged once with the quality before it and a steady link adds no line`() = runTest {
        val lines = mutableListOf<String>()
        val before = Diag.sink
        Diag.sink = Diag.Sink { _, tag, message, _ ->
            if (tag == "network" && message.startsWith("dewidebug network health")) lines += message
        }
        try {
            val health = health()
            health.now()
            health.now()
            kbps = 700
            health.now()
            health.now()
        } finally {
            Diag.sink = before
        }

        assertEquals(lines.toString(), 2, lines.size)
        assertTrue(lines[0], lines[0].startsWith("dewidebug network health unknown -> GOOD: "))
        assertTrue(lines[1], lines[1].startsWith("dewidebug network health GOOD -> WEAK: "))
    }

    @Test
    fun `a steady good link announces nothing beyond its first answer`() = runTest {
        val health = health()
        val seen = mutableListOf<LinkQuality>()
        val watching = launch { health.changes().collect { seen += it.quality } }
        runCurrent()

        advanceTimeBy(5 * JudgedNetworkHealth.RECHECK_MS)
        runCurrent()

        assertEquals(listOf(LinkQuality.GOOD), seen)
        watching.cancel()
    }
}
