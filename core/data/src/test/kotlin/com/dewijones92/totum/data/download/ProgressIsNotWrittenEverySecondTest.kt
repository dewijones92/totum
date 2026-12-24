package com.dewijones92.totum.data.download

import com.dewijones92.totum.common.HttpUrl
import com.dewijones92.totum.common.writeTextReplacing
import com.dewijones92.totum.domain.DownloadState
import com.dewijones92.totum.domain.MediaItem
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.PlayHandle
import com.dewijones92.totum.domain.PlayableItem
import com.dewijones92.totum.domain.SourceId
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.IOException
import java.time.Instant

class ProgressIsNotWrittenEverySecondTest {

    @get:Rule
    val temp = TemporaryFolder()

    private val file by lazy { File(temp.root, "downloads.json") }
    private var now = Instant.parse("2026-12-24T10:00:00Z")
    private var writes = 0
    private var diskFull = false

    private val store by lazy {
        JsonDownloadStore(
            file,
            writeList = { list, text ->
                if (diskFull) throw IOException("the disk is full")
                writes++
                list.writeTextReplacing(text, durable = true)
            },
        ) { now }
    }

    private fun item(id: String) = PlayableItem(
        MediaItem(
            MediaItemId(id),
            SourceId("feed"),
            "Episode $id",
            publishedAt = null,
            duration = null,
            mediaUrl = HttpUrl.of("https://x.example/$id.mp3"),
        ),
        PlayHandle.Podcast(),
    )

    private suspend fun progress(id: String, bytes: Long, total: Long? = TOTAL) =
        store.put(item(id), DownloadState.Downloading(bytes, total), audioOnly = true)

    private suspend fun afterARestart(id: String) = JsonDownloadStore(file).get(MediaItemId(id))

    @Test
    fun `four downloads ticking for ten minutes write the list about twice a minute, not four times a second`() =
        runTest {
            val ids = listOf("a", "b", "c", "d")
            ids.forEach { progress(it, 0, total = null) }
            assertEquals("each start is written", 4, writes)

            (1..600L).forEach { second ->
                now = now.plusSeconds(1)
                ids.forEach { progress(it, second) }
                assertEquals(DownloadState.Downloading(second, TOTAL), store.get(MediaItemId("c")))
            }

            assertTrue("$writes writes for 2400 progress updates", writes <= 4 + 20)
            assertTrue("the disk has ${diskBytesOf("d")} of 600", diskBytesOf("d") >= 570)
        }

    private suspend fun diskBytesOf(id: String) = (afterARestart(id) as DownloadState.Downloading).downloadedBytes

    @Test
    fun `everybody watching sees the progress that is not on the disk yet`() = runTest {
        progress("a", 0)
        progress("a", 7)

        assertEquals(1, writes)
        assertEquals(DownloadState.Downloading(7, TOTAL), store.observeAll().first()[MediaItemId("a")])
        assertEquals(DownloadState.Downloading(7, TOTAL), store.observeRecords().first().single().state)
    }

    @Test
    fun `every change a restart needs is on the disk at once, right after progress that is not`() = runTest {
        progress("a", 0)
        progress("a", 1)
        assertEquals(1, writes)

        store.put(item("a"), DownloadState.Downloaded("/d/a.media", audioOnly = true), audioOnly = true)
        assertEquals("a finish", DownloadState.Downloaded("/d/a.media", audioOnly = true), afterARestart("a"))

        store.relocate(MediaItemId("a"), "/lib/a.mp3")
        assertEquals("a move", DownloadState.Downloaded("/lib/a.mp3", audioOnly = true), afterARestart("a"))

        progress("a", 0)
        assertEquals("a fresh start", DownloadState.Downloading(0, TOTAL), afterARestart("a"))

        progress("a", 5)
        store.put(item("a"), DownloadState.Failed("403"), audioOnly = true)
        assertEquals("a failure", DownloadState.Failed("403"), afterARestart("a"))

        progress("a", 0)
        store.put(item("a"), DownloadState.Downloading(1, TOTAL), audioOnly = false)
        assertEquals("another variant asked for", false, JsonDownloadStore(file).request(MediaItemId("a"))?.audioOnly)

        val named = item("a").let { it.copy(item = it.item.copy(title = "Its real title")) }
        store.put(named, DownloadState.Downloading(2, TOTAL), audioOnly = false)
        assertEquals("Its real title", JsonDownloadStore(file).request(MediaItemId("a"))?.item?.item?.title)

        store.remove(MediaItemId("a"))
        assertEquals("a delete", DownloadState.NotDownloaded, afterARestart("a"))
    }

    @Test
    fun `another item's change takes the held progress to the disk with it`() = runTest {
        progress("a", 0)
        progress("a", 42)
        progress("b", 0)

        assertEquals(DownloadState.Downloading(42, TOTAL), afterARestart("a"))
    }

    @Test
    fun `a clock set back does not stop the writing`() = runTest {
        progress("a", 0)
        now = now.minusSeconds(86_400)
        progress("a", 1)

        assertEquals(DownloadState.Downloading(1, TOTAL), afterARestart("a"))
    }

    @Test
    fun `a progress write that fails is tried again by the next one`() = runTest {
        progress("a", 0)
        now = now.plusSeconds(31)
        diskFull = true
        assertTrue(runCatching { progress("a", 1) }.exceptionOrNull() is IOException)
        diskFull = false
        progress("a", 2)

        assertEquals(DownloadState.Downloading(2, TOTAL), afterARestart("a"))
    }

    private companion object {
        const val TOTAL = 1_000L
    }
}
