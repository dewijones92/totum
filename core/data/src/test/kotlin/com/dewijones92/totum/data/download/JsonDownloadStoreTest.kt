package com.dewijones92.totum.data.download

import com.dewijones92.totum.common.Breadcrumbs
import com.dewijones92.totum.common.HttpUrl
import com.dewijones92.totum.domain.DownloadState
import com.dewijones92.totum.domain.MediaItem
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.PlayHandle
import com.dewijones92.totum.domain.PlayableItem
import com.dewijones92.totum.domain.SourceId
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withTimeoutOrNull
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files
import java.time.Instant
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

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
    fun `where and why a file was filed is kept, survives a restart and is optional for older files`() = runTest {
        val store = JsonDownloadStore(file)
        val id = MediaItemId("ep-1")
        store.put(item, DownloadState.Downloaded("/d/a.media"), audioOnly = false)
        assertTrue(file.readText(), "\"filing\"" !in file.readText())

        store.relocate(id, "/lib/a.mkv", "EPISODE series/Show/Season 02: by rules; fallback: a tagged folder")
        store.relocate(id, "/lib/b.mkv")

        assertEquals(DownloadState.Downloaded("/lib/b.mkv"), JsonDownloadStore(file).get(id))
        assertTrue(file.readText(), "fallback: a tagged folder" in file.readText())
        store.put(item, DownloadState.Downloaded("/lib/b.mkv"), audioOnly = false)
        assertTrue("a later put keeps the filing note", "fallback: a tagged folder" in file.readText())
        store.put(item, DownloadState.Downloading(1, 10), audioOnly = false)
        assertTrue("a download that starts again drops it", "\"filing\"" !in file.readText())
    }

    @Test
    fun `a video copy keeps its height across a restart, and a file written before heights reads none`() = runTest {
        JsonDownloadStore(file).put(item, DownloadState.Downloaded("/d/a.media", height = 720), audioOnly = false)

        assertEquals(720, (JsonDownloadStore(file).get(MediaItemId("ep-1")) as DownloadState.Downloaded).height)

        file.writeText(file.readText().replace(Regex(",?\"height\":720"), ""))
        assertNull((JsonDownloadStore(file).get(MediaItemId("ep-1")) as DownloadState.Downloaded).height)
    }

    @Test
    fun `a finished download reads as the copy that landed while the request keeps what was asked for`() = runTest {
        val store = JsonDownloadStore(file)
        val film = DownloadState.Downloaded("/library/film.mkv", audioOnly = false, height = 1080)
        store.put(item, film, audioOnly = true)

        val id = MediaItemId("ep-1")
        listOf(store, JsonDownloadStore(file)).forEach { read ->
            val landed = read.get(id) as DownloadState.Downloaded
            assertEquals("the request overrode the copy that landed", false, landed.audioOnly)
            assertEquals(1080, landed.height)
            assertEquals(false, read.observeDownloaded().first().single().audioOnly)
            assertEquals(false, (read.observeAll().first().getValue(id) as DownloadState.Downloaded).audioOnly)
            assertEquals(false, (read.observeRecords().first().single().state as DownloadState.Downloaded).audioOnly)
            assertEquals("what was asked for is kept", true, read.request(id)?.audioOnly)
        }
    }

    @Test
    fun `a sound copy that landed from a request for the picture reads as sound`() = runTest {
        JsonDownloadStore(file).put(item, DownloadState.Downloaded("/d/a.media", audioOnly = true), audioOnly = false)

        val again = JsonDownloadStore(file)

        assertEquals(true, (again.get(MediaItemId("ep-1")) as DownloadState.Downloaded).audioOnly)
        assertEquals(false, again.request(MediaItemId("ep-1"))?.audioOnly)
    }

    @Test
    fun `a file written before the landed copy was recorded reads as it always did`() = runTest {
        JsonDownloadStore(file).put(item, DownloadState.Downloaded("/d/a.media", audioOnly = false), audioOnly = true)
        assertTrue(file.readText(), "\"landedAudioOnly\":false" in file.readText())
        file.writeText(file.readText().replace(Regex(",?\"landedAudioOnly\":false"), ""))

        val old = JsonDownloadStore(file)

        assertEquals(true, (old.get(MediaItemId("ep-1")) as DownloadState.Downloaded).audioOnly)
        assertEquals(true, old.request(MediaItemId("ep-1"))?.audioOnly)
        old.put(item, DownloadState.Downloaded("/d/b.media", audioOnly = false), audioOnly = false)
        assertEquals(false, (old.get(MediaItemId("ep-1")) as DownloadState.Downloaded).audioOnly)
    }

    @Test
    fun `a row that is not finished records no landed copy`() = runTest {
        JsonDownloadStore(file).put(item, DownloadState.Downloading(1, 10), audioOnly = true)

        assertTrue(file.readText(), "landedAudioOnly" !in file.readText())
        assertEquals(true, JsonDownloadStore(file).request(MediaItemId("ep-1"))?.audioOnly)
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

    private fun keptAside(): List<File> =
        dir.listFiles { candidate -> candidate.name.startsWith("downloads.json.unreadable-") }.orEmpty().toList()

    private fun itemNamed(id: String) = item.copy(item = item.item.copy(id = MediaItemId(id), title = "Episode $id"))

    private fun rowOf(id: String): String {
        val scratch = File(dir, "scratch-$id.json")
        runBlocking { JsonDownloadStore(scratch).put(itemNamed(id), DownloadState.Downloaded("/d/$id"), false) }
        return scratch.readText().removePrefix("[").removeSuffix("]")
    }

    @Test
    fun `an unreadable list is kept aside, so the first new job does not overwrite the only copy of it`() = runTest {
        file.writeText("not json")

        val store = JsonDownloadStore(file)
        store.put(item, DownloadState.Downloading(0, null), audioOnly = false)

        assertEquals("copies kept aside: ${keptAside()}", 1, keptAside().size)
        assertEquals("not json", keptAside().single().readText())
        assertEquals(DownloadState.Downloading(0, null), JsonDownloadStore(file).get(MediaItemId("ep-1")))
    }

    @Test
    fun `an unreadable list that is opened again is not copied again`() = runTest {
        file.writeText("not json")

        JsonDownloadStore(file)
        JsonDownloadStore(file)

        assertEquals(1, keptAside().size)
    }

    @Test
    fun `a readable list is never copied aside`() = runTest {
        JsonDownloadStore(file).put(item, DownloadState.Downloaded("/d/a.media"), audioOnly = false)

        JsonDownloadStore(file)

        assertTrue(keptAside().isEmpty())
    }

    @Test
    fun `one row that cannot be read loses only that row, and the list it came from is kept`() = runTest {
        val original = "[${rowOf("one")},{\"item\":42},${rowOf("two")}]"
        file.writeText(original)

        val store = JsonDownloadStore(file)

        val titles = store.observeRecords().first().map { it.item.item.title }
        assertEquals(listOf("Episode one", "Episode two"), titles)
        assertEquals("copies kept aside: ${keptAside()}", 1, keptAside().size)
        assertEquals(original, keptAside().single().readText())
    }

    @Test
    fun `a list that is not a list of rows keeps nothing and starts empty, but is still kept aside`() = runTest {
        file.writeText("{\"downloads\":[]}")

        assertTrue(JsonDownloadStore(file).observeRecords().first().isEmpty())
        assertEquals(1, keptAside().size)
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
    fun `whoever reads while a change is on the disk and not yet in memory gets the change`() = runBlocking {
        val id = MediaItemId("ep-1")
        val moved = DownloadState.Downloaded("/lib/a.mkv")
        val onDisk = CountDownLatch(1)
        val goOn = CountDownLatch(1)
        val store = JsonDownloadStore(file, writeList = { list, text ->
            list.writeText(text)
            if (moved.localPath in text) {
                onDisk.countDown()
                goOn.await(LONG_S, TimeUnit.SECONDS)
            }
        })
        store.put(item, DownloadState.Downloaded("/d/a.media"), audioOnly = false)
        val moving = launch(Dispatchers.IO) { store.relocate(id, moved.localPath) }
        assertTrue("the move was written", onDisk.await(LONG_S, TimeUnit.SECONDS))

        val asked = async(Dispatchers.IO) { store.get(id) }
        val listed = async(Dispatchers.IO) { store.observeRecords().first().single().state }
        val downloaded = async(Dispatchers.IO) { store.observeDownloaded().first().single().localPath }
        withTimeoutOrNull(A_MOMENT_MS) { awaitAll(asked, listed, downloaded) }
        goOn.countDown()

        assertEquals(moved, asked.await())
        assertEquals(moved, listed.await())
        assertEquals(moved.localPath, downloaded.await())
        moving.join()
    }

    @Test
    fun `removing a row says where its file was by then`() = runTest {
        val id = MediaItemId("ep-1")
        val store = JsonDownloadStore(file)
        store.put(item, DownloadState.Downloaded("/d/a.media"), audioOnly = false)
        store.relocate(id, "/lib/a.mkv")

        assertEquals(DownloadState.Downloaded("/lib/a.mkv"), store.remove(id))
        assertEquals(DownloadState.NotDownloaded, store.remove(id))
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

    @Test
    fun `an unreadable list that could not be kept aside is never overwritten, and the change is still held`() =
        runTest {
            val original = "[${rowOf("one")},{\"item\":42}]"
            file.writeText(original)
            val store = JsonDownloadStore(file, keepAside = { _, _, _ -> null })

            store.put(item, DownloadState.Downloading(0, null), audioOnly = false)

            assertEquals("the only copy was left as it was", original, file.readText())
            assertEquals(DownloadState.Downloading(0, null), store.get(MediaItemId("ep-1")))
            assertEquals(
                listOf("Episode one", "An episode"),
                store.observeRecords().first().map { it.item.item.title },
            )
        }

    @Test
    fun `the refusal to overwrite is logged with the file, and said again every hundred skipped writes`() = runTest {
        file.writeText("not json")
        val store = JsonDownloadStore(file, keepAside = { _, _, _ -> null })

        repeat(101) { index ->
            store.put(itemNamed("n$index"), DownloadState.Downloading(0, null), audioOnly = false)
        }

        val lines = Breadcrumbs.snapshot().filter { it.tag == "download" }.map { it.message }
            .filter { it.contains("was NOT written") && it.contains(file.path) }
        assertEquals(lines.toString(), 2, lines.size)
        assertTrue(lines.first(), lines.first().contains("1 change(s) not written so far"))
        assertEquals("not json", file.readText())
    }

    @Test
    fun `a list that was kept aside is written as usual`() = runTest {
        file.writeText("not json")
        val store = JsonDownloadStore(file)

        store.put(item, DownloadState.Downloading(0, null), audioOnly = false)

        assertEquals(DownloadState.Downloading(0, null), JsonDownloadStore(file).get(MediaItemId("ep-1")))
    }

    @Test
    fun `a missing list needs no copy and is written as usual`() = runTest {
        val store = JsonDownloadStore(file, keepAside = { _, _, _ -> null })

        store.put(item, DownloadState.Downloading(0, null), audioOnly = false)

        assertEquals(DownloadState.Downloading(0, null), JsonDownloadStore(file).get(MediaItemId("ep-1")))
    }

    private companion object {
        const val LONG_S = 10L
        const val A_MOMENT_MS = 500L
    }
}
