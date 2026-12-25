package com.dewijones92.totum.ui.library

import com.dewijones92.totum.domain.DownloadPhase
import com.dewijones92.totum.domain.DownloadState
import com.dewijones92.totum.domain.MediaItem
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.SourceId
import org.junit.Assert.assertEquals
import org.junit.Test

class APausedDownloadIsNotWaitingForASlotTest {

    private fun row(phase: DownloadPhase, bytes: Long = 0, total: Long? = null) = LibraryViewModel.InProgress(
        MediaItem(
            id = MediaItemId("a"),
            sourceId = SourceId("s"),
            title = "A",
            publishedAt = null,
            duration = null,
        ),
        DownloadState.Downloading(bytes, total, phase),
    )

    @Test
    fun `only a row queued for a slot, or one not yet begun, sits in the waiting section`() {
        val waiting = mapOf(
            "queued for a slot" to row(DownloadPhase.WaitingForSlot(ahead = 2, sinceMs = 0)),
            "just begun, nothing known" to row(DownloadPhase.Receiving),
            "looking up the stream" to row(DownloadPhase.LookingUp(sinceMs = 0)),
            "waiting for signal, nothing kept" to row(DownloadPhase.WaitingForSignal(sinceMs = 0, bytesKept = 0)),
            "waiting for Wi-Fi" to row(DownloadPhase.WaitingForWifi(sinceMs = 0, bytesKept = 0)),
            "retrying in a while" to row(DownloadPhase.RetryingIn(attempt = 1, atMs = 5_000, bytesKept = 0)),
            "receiving bytes" to row(DownloadPhase.Receiving, bytes = 10),
            "filled as its item plays" to row(DownloadPhase.BehindThePlayer),
        ).mapValues { it.value.isWaiting() }

        assertEquals(
            mapOf(
                "queued for a slot" to true,
                "just begun, nothing known" to true,
                "looking up the stream" to false,
                "waiting for signal, nothing kept" to false,
                "waiting for Wi-Fi" to false,
                "retrying in a while" to false,
                "receiving bytes" to false,
                "filled as its item plays" to false,
            ),
            waiting,
        )
    }
}
