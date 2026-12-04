package com.dewijones92.totum.cli.serve

import com.dewijones92.totum.common.HttpUrl
import com.dewijones92.totum.data.download.DownloadRecord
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

class HomeJobCopyHeightTest {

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
    fun `a finished job carries the height the copy was measured at`() {
        val file = tmp.newFile("film.mkv")

        val job = DownloadRecord(film, DownloadState.Downloaded(file.path, height = 720)).toJob(plan = null)

        assertEquals(720, job.height)
    }

    @Test
    fun `a copy made before heights were measured says no height rather than guessing one`() {
        val file = tmp.newFile("older.mkv")

        val job = DownloadRecord(film, DownloadState.Downloaded(file.path)).toJob(plan = null)

        assertNull(job.height)
    }

    @Test
    fun `a job still downloading has no height`() {
        val job = DownloadRecord(film, DownloadState.Downloading(10, 100)).toJob(plan = null)

        assertNull(job.height)
    }
}
