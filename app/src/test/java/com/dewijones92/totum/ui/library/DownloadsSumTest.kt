package com.dewijones92.totum.ui.library

import com.dewijones92.totum.domain.DownloadPhase
import com.dewijones92.totum.domain.DownloadState
import com.dewijones92.totum.domain.MediaItem
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.SourceId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DownloadsSumTest {

    private fun item(id: String) = MediaItem(MediaItemId(id), SourceId("s"), id, publishedAt = null, duration = null)

    private fun active(id: String, bytes: Long, total: Long?, phase: DownloadPhase = DownloadPhase.Receiving) =
        ActiveDownload.OnPhone(LibraryViewModel.InProgress(item(id), DownloadState.Downloading(bytes, total, phase)))

    @Test
    fun `it counts what runs, waits and failed, and what is still to come`() {
        val waiting = active("c", 0, null, DownloadPhase.WaitingForSlot(1, 0))
        val again = RetryRow(item("d"), 1, 5, 0, "gone", atHome = false)
        val downloads = RunningDownloads(listOf(active("a", 10, 40), active("b", 5, 6), waiting), listOf(again))

        assertEquals(
            DownloadsSum(
                running = 2,
                waiting = 2,
                failed = 3,
                bytesToCome = 31,
                sizesNotKnown = 2,
                freeBytes = 9,
                mobileBytesToday = 8,
            ),
            sumOf(downloads, failed = 3, freeBytes = 9, mobileBytesToday = 8),
        )
    }

    @Test
    fun `with nothing running, waiting or failed there is no sum`() {
        assertTrue(sumOf(RunningDownloads(emptyList(), emptyList()), 0, freeBytes = 9, mobileBytesToday = 8).isEmpty)
    }
}
