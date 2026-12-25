package com.dewijones92.totum.cli.serve

import com.dewijones92.totum.cli.serve.filing.FilePlan
import com.dewijones92.totum.cli.serve.filing.FolderLibrary
import com.dewijones92.totum.cli.serve.filing.LibraryFiler
import com.dewijones92.totum.cli.serve.filing.MoveJournal
import com.dewijones92.totum.cli.serve.filing.Shelf
import com.dewijones92.totum.cli.testsupport.OwnedScope
import com.dewijones92.totum.common.HttpUrl
import com.dewijones92.totum.common.writeTextReplacing
import com.dewijones92.totum.data.download.JsonDownloadStore
import com.dewijones92.totum.data.torrent.TorrentPlayables
import com.dewijones92.totum.domain.DownloadState
import com.dewijones92.totum.domain.MediaItem
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.PlayHandle
import com.dewijones92.totum.domain.PlayableItem
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

class FilingStoppedHalfwayTest {

    private val root = Files.createTempDirectory("filing-stopped").toFile()
    private val data = File(root, "data").apply { mkdirs() }
    private val list = File(data, "downloads.json")
    private val downloads = File(root, "media/totum").apply { mkdirs() }
    private val movies = File(root, "media/videos/movies").apply { mkdirs() }
    private val series = File(root, "media/videos/series").apply { mkdirs() }
    private val library = FolderLibrary(mapOf(Shelf.MOVIES to movies, Shelf.SERIES to series))
    private val scope = OwnedScope()
    private val notes = MoveJournal.ofFilings(data)
    private val downloaded = File(downloads, "abc.media")
    private val filed = File(movies, "Toy Story 5 (2026)/Toy Story 5 (2026).mkv")
    private val id = MediaItemId("torrent:abc:1")
    private val film = PlayableItem(
        MediaItem(
            id = id,
            sourceId = TorrentPlayables.SOURCE,
            title = "Toy Story 5",
            publishedAt = null,
            duration = null,
            author = "Toy.Story.5.2026.1080p.x265.10bit",
            mediaUrl = HttpUrl.of("http://gluetun:8090/stream/Toy%20Story%205%20(2026)%20x265.mkv?link=abc&index=1"),
        ),
        PlayHandle.Podcast(),
    )

    @After
    fun clean() {
        try {
            scope.shutDown()
        } finally {
            root.deleteRecursively()
        }
    }

    private fun filer(sidecars: ((File) -> List<File>)? = null) = LibraryFiler(
        library,
        null,
        decide = {
            FilePlan(FilePlan.Action.MOVIE, "movies", "Toy Story 5 (2026)", "Toy Story 5 (2026).mkv", "a film")
        },
        sidecars = sidecars,
    )

    private suspend fun stored(writeList: (File, String) -> Unit = { file, text -> file.writeTextReplacing(text) }) =
        JsonDownloadStore(list, writeList = writeList).also {
            it.put(film, DownloadState.Downloaded(downloaded.path), audioOnly = false)
        }

    private fun start(store: JsonDownloadStore, filer: LibraryFiler = filer(), notes: MoveJournal = this.notes) =
        HomeFiling(store, downloads, filer, filings = notes).start(scope, store.observeRecords())

    private suspend fun placeOf(store: JsonDownloadStore) = (store.get(id) as DownloadState.Downloaded).localPath

    private suspend fun savedPlace() = placeOf(JsonDownloadStore(list))

    private suspend fun until(check: suspend () -> Boolean) = withTimeout(10_000) {
        while (!check()) delay(20)
    }

    private fun write(at: File, text: String = "film") = at.apply {
        parentFile.mkdirs()
        writeText(text)
    }

    @Test
    fun `a stop before the move leaves nothing behind and the film is filed at the next start`() = runBlocking {
        val store = stored()
        write(downloaded)
        notes.note(downloaded.path, filed.path)

        start(store)
        until { savedPlace() == filed.canonicalPath && notes.pending().isEmpty() }

        assertEquals("film", filed.readText())
        assertEquals(listOf(filed.name), filed.parentFile.list()!!.toList())
    }

    @Test
    fun `a stop between the move and the save is finished at the next start`() = runBlocking {
        val store = stored()
        write(filed)
        filed.setLastModified(0)
        notes.note(downloaded.path, filed.path)

        start(store)
        until { savedPlace() == filed.path && notes.pending().isEmpty() }
    }

    @Test
    fun `the note is kept while neither file can be seen, and finished when the disk is back`() = runBlocking {
        val note = listOf(downloaded.path to filed.path)
        val store = stored()
        notes.note(downloaded.path, filed.path)

        start(store)
        until { "the downloaded file is missing" in list.readText() }
        assertEquals(note, notes.pending())

        write(filed)
        filed.setLastModified(0)
        start(JsonDownloadStore(list))
        until { savedPlace() == filed.path && notes.pending().isEmpty() }
    }

    @Test
    fun `the place is saved before the subtitle files are made, so a stop there loses nothing`() = runBlocking {
        val store = stored()
        write(downloaded)
        val making = CountDownLatch(1)
        val stop = CountDownLatch(1)
        val slow = filer {
            making.countDown()
            stop.await(20, TimeUnit.SECONDS)
            emptyList()
        }

        start(store, slow)
        try {
            assertTrue("the subtitles were never started", making.await(10, TimeUnit.SECONDS))
            assertEquals(filed.canonicalPath, savedPlace())
            assertEquals(emptyList<Pair<String, String>>(), notes.pending())
        } finally {
            stop.countDown()
        }
    }

    @Test
    fun `subtitle files that cannot be made do not lose the film's place`() = runBlocking {
        val store = stored()
        write(downloaded)

        start(store, filer { throw IOException("no ffmpeg here") })
        until { savedPlace() == filed.canonicalPath }

        assertEquals(emptyList<Throwable>(), scope.uncaught)
    }

    @Test
    fun `a save that fails after the move is tried again, and the note stays until it works`() = runBlocking {
        val failures = AtomicInteger()
        val full = AtomicInteger(0)
        val store = stored { file, text ->
            if (full.get() == 1) {
                failures.incrementAndGet()
                throw IOException("no space left on device")
            }
            file.writeTextReplacing(text)
        }
        write(downloaded)
        full.set(1)

        start(store)
        until { failures.get() > 0 }

        assertTrue(filed.isFile)
        assertEquals(downloaded.path, savedPlace())
        assertEquals(listOf(downloaded.path to filed.canonicalPath), notes.pending())

        full.set(0)
        until { savedPlace() == filed.canonicalPath && notes.pending().isEmpty() }
    }

    @Test
    fun `a film is not moved when the move cannot be noted first`() = runBlocking {
        val store = stored()
        write(downloaded)
        val notAFolder = File(root, "not-a-folder").apply { writeText("x") }

        start(store, notes = MoveJournal.ofFilings(notAFolder))
        until { "left where it was" in list.readText() }

        assertTrue(downloaded.isFile)
        assertFalse(filed.exists())
    }

    @Test
    fun `a film moved before there were notes is found by its name and the time it was written`() = runBlocking {
        val store = stored()
        write(filed)

        start(store)
        until { savedPlace() == filed.path }
    }

    @Test
    fun `an older copy of the same film is not taken for the one that was downloaded`() = runBlocking {
        val store = stored()
        write(filed).setLastModified(System.currentTimeMillis() - TimeUnit.DAYS.toMillis(30))

        start(store)
        until { "the downloaded file is missing" in list.readText() }

        assertEquals(downloaded.path, savedPlace())
    }

    @Test
    fun `two files that could both be the film are left for a person`() = runBlocking {
        val store = stored()
        write(filed)
        write(File(filed.parentFile, "Toy Story 5 (2026) (2).mkv"))

        start(store)
        until { "the downloaded file is missing" in list.readText() }

        assertEquals(downloaded.path, savedPlace())
    }
}
