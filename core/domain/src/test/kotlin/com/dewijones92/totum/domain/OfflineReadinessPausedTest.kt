package com.dewijones92.totum.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class OfflineReadinessPausedTest {

    private fun readiness(vararg states: DownloadState): OfflineReadiness {
        val byId = states.mapIndexed { index, state -> MediaItemId("v$index") to state }.toMap()
        return OfflineReadiness.of(byId.keys.toList(), stateOf = { byId.getValue(it) })
    }

    private fun paused(phase: DownloadPhase) = DownloadState.Downloading(40, 100, phase)

    @Test
    fun `an item paused for signal is counted as paused, not as still to fetch`() {
        val summary = readiness(
            paused(DownloadPhase.WaitingForSignal(sinceMs = 0, bytesKept = 40)),
            paused(DownloadPhase.WaitingForSignal(sinceMs = 0, bytesKept = 0)),
            DownloadState.Downloading(10, 100),
            DownloadState.Downloaded("/tmp/a", audioOnly = true),
        )

        assertEquals("two are paused for signal", 2, summary.pausedForSignal)
        assertEquals("only the one moving bytes is downloading", 1, summary.downloading)
        assertEquals(4, summary.total)
    }

    @Test
    fun `a queue whose every download is paused for signal is not settled and is not downloading`() {
        val summary = readiness(
            paused(DownloadPhase.WaitingForSignal(sinceMs = 0, bytesKept = 40)),
            paused(DownloadPhase.WaitingForSignal(sinceMs = 0, bytesKept = 0)),
        )

        assertEquals(0, summary.downloading)
        assertEquals(2, summary.pausedForSignal)
        assertFalse(summary.settled)
    }

    @Test
    fun `waiting for Wi-Fi and a timed retry stay with the downloading count`() {
        val summary = readiness(
            paused(DownloadPhase.WaitingForWifi(sinceMs = 0, bytesKept = 0)),
            paused(DownloadPhase.RetryingIn(attempt = 1, atMs = 5_000, bytesKept = 0, reason = "timed out")),
        )

        assertEquals(0, summary.pausedForSignal)
        assertEquals(2, summary.downloading)
    }
}
