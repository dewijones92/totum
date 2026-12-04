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
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class HomeJobFileKeyTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private fun playable(id: String) = PlayableItem(
        MediaItem(
            MediaItemId(id),
            SourceId("s"),
            "A made up film",
            publishedAt = null,
            duration = null,
            mediaUrl = HttpUrl.of("https://totum.home/ts/stream/film.mkv"),
        ),
        PlayHandle.Podcast(),
    )

    private fun done(id: String, path: String) = DownloadRecord(
        playable(id),
        DownloadState.Downloaded(path)
    ).toJob(null)

    @Test
    fun `two jobs on one file carry the same key, however the path is spelled`() {
        val file = tmp.newFile("film.mkv")
        tmp.newFolder("a")

        val first = done("torrent:abc:1", file.path)
        val second = done("jellyfin:0a1b2c3d", File(file.parentFile, "a/../film.mkv").path)

        assertNotNull(first.fileKey)
        assertEquals(first.fileKey, second.fileKey)
    }

    @Test
    fun `jobs on different files carry different keys`() {
        val one = done("torrent:abc:1", tmp.newFile("one.mkv").path)
        val two = done("torrent:def:1", tmp.newFile("two.mkv").path)

        assertNotEquals(one.fileKey, two.fileKey)
    }

    @Test
    fun `a job that is not finished has no key`() {
        val running = DownloadRecord(playable("torrent:abc:1"), DownloadState.Downloading(10, 100)).toJob(null)

        assertNull(running.fileKey)
    }
}
