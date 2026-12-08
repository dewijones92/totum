package com.dewijones92.totum.ui.library

import com.dewijones92.totum.data.backup.toBackup
import com.dewijones92.totum.data.download.RetryPlan
import com.dewijones92.totum.data.home.HomeJob
import com.dewijones92.totum.data.home.HomeJobState
import com.dewijones92.totum.data.home.HomeRetry
import com.dewijones92.totum.domain.DownloadState
import com.dewijones92.totum.domain.MediaItem
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.PlayHandle
import com.dewijones92.totum.domain.PlayableItem
import com.dewijones92.totum.domain.SourceId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ActiveDownloadsTest {

    private fun phoneItem(id: String, author: String? = null) = MediaItem(
        id = MediaItemId(id),
        sourceId = SourceId("torrent"),
        title = "title $id",
        publishedAt = null,
        duration = null,
        author = author,
    )

    private fun onPhone(id: String, downloaded: Long = 10, total: Long? = 100) =
        LibraryViewModel.InProgress(phoneItem(id), DownloadState.Downloading(downloaded, total))

    private fun failedWithPlan(id: String) =
        LibraryViewModel.Failed(phoneItem(id), "timeout", RetryPlan(2, 4, 1_000L))

    private fun job(
        id: String,
        state: HomeJobState,
        bytes: Long = 0,
        total: Long? = 1_000,
        retry: HomeRetry? = null,
    ) = HomeJob(
        id,
        PlayableItem(phoneItem(id), PlayHandle.Podcast()).toBackup(),
        state,
        audioOnly = false,
        bytes = bytes,
        totalBytes = total,
        retry = retry,
    )

    @Test
    fun `a job the Pi is downloading is an active download with its own progress`() {
        val active = activeDownloads(emptyList(), listOf(job("torrent:aaa:1", HomeJobState.DOWNLOADING, bytes = 250)))

        val row = active.single() as ActiveDownload.AtHome
        assertEquals(0.25f, row.fraction!!, 0.0001f)
        assertEquals("torrent:aaa:1", row.id.value)
        assertEquals(false, row.waiting)
    }

    @Test
    fun `a job the Pi has queued is waiting, and a finished or failed one is not active at all`() {
        val active = activeDownloads(
            emptyList(),
            listOf(
                job("torrent:aaa:1", HomeJobState.WAITING),
                job("torrent:aaa:2", HomeJobState.DONE),
                job("torrent:aaa:3", HomeJobState.FAILED),
            ),
        )

        assertEquals(listOf("torrent:aaa:1"), active.map { it.id.value })
        assertTrue(active.single().waiting)
    }

    @Test
    fun `a Pi job that is retrying is a retry row, not an active download`() {
        val retrying = job("torrent:aaa:1", HomeJobState.WAITING, retry = HomeRetry(2, 4, 5_000L))

        assertTrue(activeDownloads(emptyList(), listOf(retrying)).isEmpty())
        val row = retryRows(emptyList(), listOf(retrying)).single()
        assertEquals(2, row.attempt)
        assertEquals(4, row.of)
        assertEquals(5_000L, row.atMs)
        assertTrue(row.atHome)
    }

    @Test
    fun `the phone's own download of an item wins over a Pi job for the same item`() {
        val active = activeDownloads(
            listOf(onPhone("torrent:aaa:1")),
            listOf(job("torrent:aaa:1", HomeJobState.DOWNLOADING)),
        )

        assertEquals(1, active.size)
        assertTrue(active.single() is ActiveDownload.OnPhone)
    }

    @Test
    fun `the summary counts what the Pi is downloading as running`() {
        val summary = downloadsSummary(
            onPhone = 3,
            inProgress = listOf(onPhone("a")),
            failed = listOf(failedWithPlan("b"), LibraryViewModel.Failed(phoneItem("c"), "gone")),
            home = listOf(
                job("torrent:aaa:1", HomeJobState.DOWNLOADING),
                job("torrent:aaa:2", HomeJobState.WAITING),
                job("torrent:aaa:3", HomeJobState.WAITING, retry = HomeRetry(1, 3, 1L)),
                job("torrent:aaa:4", HomeJobState.DONE),
            ),
        )

        assertEquals("one phone download, two Pi downloads, two retrying", 5, summary.running)
        assertEquals("only what has stopped for good", 1, summary.failed)
        assertEquals(3, summary.onPhone)
    }

    @Test
    fun `an item the phone is downloading and the Pi is retrying shows once, under In progress, and is counted once`() {
        val running = runningDownloads(
            inProgress = listOf(onPhone("torrent:aaa:1")),
            failed = emptyList(),
            home = listOf(job("torrent:aaa:1", HomeJobState.WAITING, retry = HomeRetry(2, 4, 5_000L))),
        )

        assertEquals(listOf("torrent:aaa:1"), running.active.map { it.id.value })
        assertTrue("not also under Retrying: ${running.retrying.map { it.id.value }}", running.retrying.isEmpty())
        assertEquals(1, running.count)
    }

    @Test
    fun `an item the phone is retrying and the Pi is downloading shows once, under Retrying, and is counted once`() {
        val running = runningDownloads(
            inProgress = emptyList(),
            failed = listOf(failedWithPlan("torrent:aaa:1")),
            home = listOf(job("torrent:aaa:1", HomeJobState.DOWNLOADING)),
        )

        assertTrue("not also under In progress: ${running.active.map { it.id.value }}", running.active.isEmpty())
        assertEquals(listOf("torrent:aaa:1"), running.retrying.map { it.id.value })
        assertEquals(1, running.count)
    }

    @Test
    fun `every item appears once across both running lists, whichever places it is running in`() {
        val running = runningDownloads(
            inProgress = listOf(onPhone("a"), onPhone("b")),
            failed = listOf(failedWithPlan("c"), failedWithPlan("d")),
            home = listOf(
                job("a", HomeJobState.WAITING, retry = HomeRetry(1, 3, 1L)),
                job("b", HomeJobState.DOWNLOADING),
                job("c", HomeJobState.DOWNLOADING),
                job("d", HomeJobState.WAITING, retry = HomeRetry(1, 3, 1L)),
                job("e", HomeJobState.DOWNLOADING),
                job("f", HomeJobState.WAITING, retry = HomeRetry(1, 3, 1L)),
            ),
        )

        val ids = running.active.map { it.id.value } + running.retrying.map { it.id.value }
        assertEquals(ids.toString(), ids.toSet().size, ids.size)
        assertEquals(setOf("a", "b", "c", "d", "e", "f"), ids.toSet())
        assertEquals(6, running.count)
    }

    @Test
    fun `the hub summary counts an item the phone and the Pi both run once`() {
        val summary = downloadsSummary(
            onPhone = 0,
            inProgress = listOf(onPhone("torrent:aaa:1")),
            failed = emptyList(),
            home = listOf(job("torrent:aaa:1", HomeJobState.WAITING, retry = HomeRetry(2, 4, 5_000L))),
        )

        assertEquals(1, summary.running)
    }

    @Test
    fun `a group counts the files that finished beside the ones still going`() {
        val members = (1..5).map { ActiveDownload.OnPhone(onPhone("torrent:aaa:$it", downloaded = 50)) }

        val summary = summarise(members, finishedOutsideGroup = 15)

        assertEquals(20, summary.total)
        assertEquals(5, summary.files)
        assertEquals(15, summary.finished)
        assertEquals((15 + 2.5f) / 20f, summary.fraction!!, 0.0001f)
    }

    @Test
    fun `a file finished in two places is counted once`() {
        val finished = finishedOutside(
            finishedIds = listOf("torrent:aaa:1", "torrent:aaa:1", "torrent:aaa:2", "torrent:aaa:3"),
            activeIds = listOf("torrent:aaa:3"),
        )

        assertEquals(mapOf("aaa" to 2), finished)
    }

    @Test
    fun `files of one torrent across the phone and the Pi fold into one group`() {
        val active = activeDownloads(
            listOf(onPhone("torrent:aaa:1")),
            listOf(job("torrent:aaa:2", HomeJobState.DOWNLOADING)),
        )

        val folded = foldActive(active)

        assertEquals(1, folded.size)
        assertEquals(2, folded.fileCount())
    }
}
