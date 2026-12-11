package com.dewijones92.totum.data.network

import com.dewijones92.totum.data.download.ControllableConnectivity
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

class AThrottledStreamIsNotAWeakLinkTest {

    private var kbps: Int? = 67_251
    private var serverBlamed = false

    private fun TestScope.health() = JudgedNetworkHealth(
        connectivity = ControllableConnectivity(),
        downstreamKbps = { kbps },
        clockMs = { testScheduler.currentTime },
        recheckMs = 15_000,
        serverBlamed = { serverBlamed },
    )

    @Test
    fun `two stalls on a fast link whose stream the server is holding back leave the link good`() = runTest {
        serverBlamed = true
        val health = health()

        health.noteTrouble(LinkTrouble.PLAYBACK_STALL)
        health.noteTrouble(LinkTrouble.PLAYBACK_STALL)

        assertEquals(
            "report 20261211T190737: two stalls on a 67 Mbit/s link went WEAK although the server was the cause",
            LinkQuality.GOOD,
            health.now().quality,
        )
    }

    @Test
    fun `two stalls with nobody blamed still make a link weak`() = runTest {
        serverBlamed = false
        val health = health()

        health.noteTrouble(LinkTrouble.PLAYBACK_STALL)
        health.noteTrouble(LinkTrouble.PLAYBACK_STALL)

        assertEquals(LinkQuality.WEAK, health.now().quality)
    }

    @Test
    fun `a server blamed on a link that is not known to be fast does not excuse the stalls`() = runTest {
        serverBlamed = true
        kbps = 900
        val slow = health()
        slow.noteTrouble(LinkTrouble.PLAYBACK_STALL)
        slow.noteTrouble(LinkTrouble.PLAYBACK_STALL)
        assertEquals(LinkQuality.WEAK, slow.now().quality)

        kbps = null
        val unknown = health()
        unknown.noteTrouble(LinkTrouble.PLAYBACK_STALL)
        unknown.noteTrouble(LinkTrouble.PLAYBACK_STALL)
        assertEquals(LinkQuality.WEAK, unknown.now().quality)
    }

    @Test
    fun `only a stall is excused, a lost connection or an unreachable stream still counts`() = runTest {
        serverBlamed = true
        val health = health()

        health.noteTrouble(LinkTrouble.STREAM_UNREACHABLE)
        health.noteTrouble(LinkTrouble.CONNECTION_LOST)

        assertEquals(LinkQuality.WEAK, health.now().quality)
    }
}
