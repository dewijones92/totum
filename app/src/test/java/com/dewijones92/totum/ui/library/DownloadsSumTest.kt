package com.dewijones92.totum.ui.library

import com.dewijones92.totum.data.backup.BackupItem
import com.dewijones92.totum.data.download.KeptFacts
import com.dewijones92.totum.data.home.HomeJob
import com.dewijones92.totum.data.home.HomeJobState
import com.dewijones92.totum.data.home.HomeRetry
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

    private val aMinute = 60_000L

    @Test
    fun `one that waits for Wi-Fi, for signal or for its next try waits, and does not run`() {
        val held = listOf(
            DownloadPhase.WaitingForWifi(0, 0),
            DownloadPhase.WaitingForSignal(0, 0),
            DownloadPhase.RetryingIn(1, aMinute, 5, "gone"),
        )
        val downloads = RunningDownloads(held.map { active("$it", 5, 10, it) } + active("a", 5, 10), emptyList())

        val sum = sumOf(downloads, 0, null, null)

        assertEquals(1 to 3, sum.running to sum.waiting)
    }

    private fun job(id: String, state: HomeJobState, facts: KeptFacts? = null, retry: HomeRetry? = null) = HomeJob(
        id,
        BackupItem(id, "s", id, contentKind = "STANDARD", playbackType = "VIDEO"),
        state,
        audioOnly = false,
        bytes = 4,
        totalBytes = 10,
        retry = retry,
        facts = facts,
    )

    @Test
    fun `what the Pi tries again has a size, which is still to come`() {
        val again = job("a", HomeJobState.WAITING, retry = HomeRetry(1, 5, aMinute))

        val sum = sumOf(runningDownloads(emptyList(), emptyList(), listOf(again)), 0, null, null)

        assertEquals(6L to 0, sum.bytesToCome to sum.sizesNotKnown)
    }

    @Test
    fun `of a film whose picture comes first, the size of the sound is not known yet`() {
        val picture = job("a", HomeJobState.DOWNLOADING, KeptFacts(carries = "PICTURE"))
        val downloads = runningDownloads(
            listOf(LibraryViewModel.InProgress(item("b"), DownloadState.Downloading(1, 10))),
            emptyList(),
            listOf(picture),
        )

        assertEquals(1, sumOf(downloads, 0, null, null).sizesNotKnown)
        assertEquals(2, sumOf(downloads, 0, null, null, pictures = setOf(MediaItemId("b"))).sizesNotKnown)
    }

    @Test
    fun `what failed on the Pi counts too, and once when it failed on both`() {
        val home = listOf(
            job("a", HomeJobState.FAILED),
            job("b", HomeJobState.FAILED),
            job("c", HomeJobState.DONE),
            job("d", HomeJobState.FAILED, retry = HomeRetry(1, 5, aMinute)),
        )

        assertEquals(3, failedInAll(setOf("b", "x").map(::MediaItemId), home))
    }

    @Test
    fun `with nothing running, waiting or failed there is no sum`() {
        assertTrue(sumOf(RunningDownloads(emptyList(), emptyList()), 0, freeBytes = 9, mobileBytesToday = 8).isEmpty)
    }
}
