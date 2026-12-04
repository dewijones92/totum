package com.dewijones92.totum.cli.serve

import com.dewijones92.totum.common.HttpUrl
import com.dewijones92.totum.data.download.DownloadRecord
import com.dewijones92.totum.data.download.RetryPlan
import com.dewijones92.totum.data.home.HomeJobState
import com.dewijones92.totum.data.home.HomeRetry
import com.dewijones92.totum.domain.DownloadPhase
import com.dewijones92.totum.domain.DownloadState
import com.dewijones92.totum.domain.MediaItem
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.PlayHandle
import com.dewijones92.totum.domain.PlayableItem
import com.dewijones92.totum.domain.SourceId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class APausedDownloadShowsAsWaitingAtHomeTest {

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
    fun `a download waiting to retry is a waiting job with its retry, and keeps the bytes it holds`() {
        val job = DownloadRecord(
            film,
            DownloadState.Downloading(40, 100, DownloadPhase.RetryingIn(attempt = 2, atMs = 9_000, bytesKept = 40)),
        ).toJob(plan = RetryPlan(attempt = 2, of = 4, atMs = 9_000))

        assertEquals(HomeJobState.WAITING, job.state)
        assertEquals(HomeRetry(2, 4, 9_000), job.retry)
        assertEquals(40L, job.bytes)
    }

    @Test
    fun `a download that is receiving stays a downloading job`() {
        val job = DownloadRecord(film, DownloadState.Downloading(40, 100)).toJob(plan = null)

        assertEquals(HomeJobState.DOWNLOADING, job.state)
        assertNull(job.retry)
    }
}
