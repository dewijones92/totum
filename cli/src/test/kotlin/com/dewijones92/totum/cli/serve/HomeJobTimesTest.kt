package com.dewijones92.totum.cli.serve

import com.dewijones92.totum.common.HttpUrl
import com.dewijones92.totum.data.download.DownloadRecord
import com.dewijones92.totum.data.home.HomeJobState
import com.dewijones92.totum.data.home.addedAtEpochMs
import com.dewijones92.totum.domain.DownloadState
import com.dewijones92.totum.domain.MediaItem
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.PlayHandle
import com.dewijones92.totum.domain.PlayableItem
import com.dewijones92.totum.domain.SourceId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.time.Instant

class HomeJobTimesTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private val film = PlayableItem(
        MediaItem(
            MediaItemId("torrent:abc:1"),
            SourceId("torrent"),
            "A film",
            publishedAt = null,
            duration = null,
            mediaUrl = HttpUrl.of("https://totum.home/ts/stream/film.mkv"),
        ),
        PlayHandle.Podcast(),
    )

    @Test
    fun `a job carries the times the store recorded`() {
        val file = tmp.newFile("film.mkv")
        val job = DownloadRecord(
            film,
            DownloadState.Downloaded(file.path),
            queuedAt = Instant.ofEpochMilli(1_000),
            downloadedAt = Instant.ofEpochMilli(5_000),
        ).toJob(plan = null)

        assertEquals(HomeJobState.DONE, job.state)
        assertEquals(1_000L, job.queuedAtEpochMs)
        assertEquals(5_000L, job.finishedAtEpochMs)
        assertEquals(5_000L, job.addedAtEpochMs)
    }

    @Test
    fun `a finished job with no recorded time takes its file's modification time`() {
        val file = tmp.newFile("film.mkv").apply { setLastModified(7_000_000) }

        val job = DownloadRecord(film, DownloadState.Downloaded(file.path)).toJob(plan = null)

        assertEquals(7_000_000L, job.finishedAtEpochMs)
        assertNull("it was never recorded when this was queued", job.queuedAtEpochMs)
    }

    @Test
    fun `a finished job whose file cannot be seen has no finish time rather than an invented one`() {
        val job = DownloadRecord(film, DownloadState.Downloaded("/nowhere/film.mkv")).toJob(plan = null)

        assertNull(job.finishedAtEpochMs)
        assertNull(job.addedAtEpochMs)
    }

    @Test
    fun `a job still downloading has a queued time and no finish time`() {
        val job = DownloadRecord(
            film,
            DownloadState.Downloading(10, 100),
            queuedAt = Instant.ofEpochMilli(1_000),
        ).toJob(plan = null)

        assertEquals(1_000L, job.queuedAtEpochMs)
        assertNull(job.finishedAtEpochMs)
        assertEquals(1_000L, job.addedAtEpochMs)
    }
}
