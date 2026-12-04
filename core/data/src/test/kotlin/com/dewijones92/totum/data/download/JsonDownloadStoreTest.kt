package com.dewijones92.totum.data.download

import com.dewijones92.totum.common.HttpUrl
import com.dewijones92.totum.domain.DownloadState
import com.dewijones92.totum.domain.MediaItem
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.PlayHandle
import com.dewijones92.totum.domain.PlayableItem
import com.dewijones92.totum.domain.SourceId
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files
import java.time.Instant

class JsonDownloadStoreTest {

    private val dir = Files.createTempDirectory("store").toFile()
    private val file = File(dir, "downloads.json")

    private val item = PlayableItem(
        MediaItem(
            MediaItemId("ep-1"),
            SourceId("feed"),
            "An episode",
            publishedAt = null,
            duration = null,
            mediaUrl = HttpUrl.of("https://x.example/a.mp3"),
        ),
        PlayHandle.Podcast(),
    )

    @Test
    fun `what was recorded is there after a restart`() = runTest {
        JsonDownloadStore(file).put(item, DownloadState.Downloaded("/d/a.media", audioOnly = true), audioOnly = true)
        val again = JsonDownloadStore(file)
        assertEquals(DownloadState.Downloaded("/d/a.media", audioOnly = true), again.get(MediaItemId("ep-1")))
        assertEquals("An episode", again.observeDownloaded().first().single().playable.item.title)
        assertEquals(true, again.request(MediaItemId("ep-1"))?.audioOnly)
    }

    @Test
    fun `a video copy keeps its height across a restart, and a file written before heights reads none`() = runTest {
        JsonDownloadStore(file).put(item, DownloadState.Downloaded("/d/a.media", height = 720), audioOnly = false)

        assertEquals(720, (JsonDownloadStore(file).get(MediaItemId("ep-1")) as DownloadState.Downloaded).height)

        file.writeText(file.readText().replace(Regex(",?\"height\":720"), ""))
        assertNull((JsonDownloadStore(file).get(MediaItemId("ep-1")) as DownloadState.Downloaded).height)
    }

    @Test
    fun `progress and failures are kept, and removing forgets`() = runTest {
        val store = JsonDownloadStore(file)
        store.put(item, DownloadState.Downloading(10, 100), audioOnly = false)
        assertEquals(DownloadState.Downloading(10, 100), JsonDownloadStore(file).get(MediaItemId("ep-1")))
        store.put(item, DownloadState.Failed("403"), audioOnly = false)
        assertEquals(DownloadState.Failed("403"), JsonDownloadStore(file).get(MediaItemId("ep-1")))
        store.remove(MediaItemId("ep-1"))
        assertEquals(DownloadState.NotDownloaded, JsonDownloadStore(file).get(MediaItemId("ep-1")))
    }

    @Test
    fun `a job records when it was queued and when it finished, and keeps both across a restart`() = runTest {
        var clock = Instant.parse("2026-12-01T10:00:00Z")
        val store = JsonDownloadStore(file) { clock }
        store.put(item, DownloadState.Downloading(0, null), audioOnly = false)
        clock = Instant.parse("2026-12-01T10:05:00Z")
        store.put(item, DownloadState.Downloading(50, 100), audioOnly = false)
        assertEquals(Instant.parse("2026-12-01T10:00:00Z"), store.observeRecords().first().single().queuedAt)
        assertNull("not finished yet", store.observeRecords().first().single().downloadedAt)

        clock = Instant.parse("2026-12-01T10:30:00Z")
        store.put(item, DownloadState.Downloaded("/d/a.media"), audioOnly = false)

        val record = JsonDownloadStore(file).observeRecords().first().single()
        assertEquals("queued stays when it was first asked for", Instant.parse("2026-12-01T10:00:00Z"), record.queuedAt)
        assertEquals(Instant.parse("2026-12-01T10:30:00Z"), record.downloadedAt)
    }

    @Test
    fun `a row from before queue times were kept has no queued time, rather than the time it finished`() = runTest {
        JsonDownloadStore(file) { Instant.parse("2026-11-01T09:00:00Z") }
            .put(item, DownloadState.Downloaded("/d/a.media"), audioOnly = false)
        file.writeText(file.readText().replace(Regex(""","queuedAtMs":\d+"""), ""))
        val store = JsonDownloadStore(file) { Instant.parse("2026-12-01T10:30:00Z") }

        store.put(item, DownloadState.Downloaded("/d/a.media"), audioOnly = false)

        val record = store.observeRecords().first().single()
        assertNull(record.queuedAt)
    }

    @Test
    fun `an unreadable file starts empty rather than failing`() = runTest {
        file.writeText("not json")
        assertTrue(JsonDownloadStore(file).observeRecords().first().isEmpty())
    }

    @Test
    fun `a write that fails leaves memory where the disk is and tells the caller`() = runTest {
        val blocker = File(dir, "not-a-folder").apply { writeText("a file where a folder should be") }
        val store = JsonDownloadStore(File(blocker, "downloads.json"))

        val failure = runCatching {
            store.put(
                item,
                DownloadState.Downloaded("/d/a.media"),
                audioOnly = true
            )
        }.exceptionOrNull()

        assertTrue("the caller is told: $failure", failure != null)
        assertEquals(DownloadState.NotDownloaded, store.get(MediaItemId("ep-1")))
        assertTrue(store.observeRecords().first().isEmpty())
    }

    @Test
    fun `a failed write does not stop the next one from landing`() = runTest {
        val store = JsonDownloadStore(file)
        store.put(item, DownloadState.Downloading(10, 100), audioOnly = false)
        file.delete()
        file.mkdirs()
        File(file, "in-the-way").writeText("a folder with something in it cannot be replaced by a file")
        runCatching { store.put(item, DownloadState.Downloaded("/d/a.media"), audioOnly = false) }
        assertEquals(
            "the failed change was not published",
            DownloadState.Downloading(10, 100),
            store.get(MediaItemId("ep-1"))
        )

        file.deleteRecursively()
        store.put(item, DownloadState.Downloaded("/d/a.media"), audioOnly = false)

        assertEquals(DownloadState.Downloaded("/d/a.media"), JsonDownloadStore(file).get(MediaItemId("ep-1")))
    }
}
