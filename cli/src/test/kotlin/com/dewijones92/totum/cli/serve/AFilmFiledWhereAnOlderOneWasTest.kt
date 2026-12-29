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
import com.dewijones92.totum.domain.WATCH_PREFIX
import com.dewijones92.totum.polite.Politeness
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.util.concurrent.atomic.AtomicInteger

class AFilmFiledWhereAnOlderOneWasTest {

    private val root = Files.createTempDirectory("filed-again").toFile().canonicalFile
    private val data = File(root, "data").apply { mkdirs() }
    private val list = File(data, "downloads.json")
    private val downloads = File(root, "media/totum").apply { mkdirs() }
    private val movies = File(root, "media/videos/movies").apply { mkdirs() }
    private val series = File(root, "media/videos/series").apply { mkdirs() }
    private val scope = OwnedScope()
    private val notes = MoveJournal.ofFilings(data)
    private val fetched = File(downloads, "newer.media")
    private val filed = File(movies, "A Made Up Film (2026)/A Made Up Film (2026).mkv")
    private val filer = LibraryFiler(
        FolderLibrary(mapOf(Shelf.MOVIES to movies, Shelf.SERIES to series)),
        null,
        decide = {
            FilePlan(FilePlan.Action.MOVIE, "movies", "A Made Up Film (2026)", "A Made Up Film (2026).mkv", "a film")
        },
    )

    @After
    fun clean() {
        try {
            scope.shutDown()
        } finally {
            root.deleteRecursively()
        }
    }

    private fun item(id: String) = PlayableItem(
        MediaItem(
            id = MediaItemId(id),
            sourceId = TorrentPlayables.SOURCE,
            title = "A Made Up Film",
            publishedAt = null,
            duration = null,
            author = "A.Made.Up.Film.2026.1080p",
            mediaUrl = HttpUrl.of("http://gluetun:8090/stream/A%20Made%20Up%20Film%20(2026).mkv?link=abc&index=1"),
        ),
        PlayHandle.Podcast(),
    )

    private suspend fun JsonDownloadStore.holds(id: String, at: File) =
        put(item(id), DownloadState.Downloaded(at.path), audioOnly = false)

    private fun home() = HomeDownloads(data, downloads, scope, freeFloorBytes = 0, filer = filer, polite = Politeness())

    private fun start(store: JsonDownloadStore) =
        HomeFiling(store, downloads, filer, filings = notes).start(scope, store.observeRecords())

    private suspend fun saved(): Map<String, String> = JsonDownloadStore(list).observeRecords().first()
        .associate { it.item.item.id.value to (it.state as DownloadState.Downloaded).localPath }

    private suspend fun until(check: suspend () -> Boolean) = withTimeout(10_000) {
        while (!check()) delay(20)
    }

    private fun write(at: File, text: String) = at.apply {
        parentFile.mkdirs()
        writeText(text)
    }

    @Test
    fun `the older record goes, and the newer film stays with its own bytes and its own record`() = runBlocking {
        val store = JsonDownloadStore(list)
        store.holds(OLDER, at = filed)
        store.holds(NEWER, at = fetched)
        write(fetched, "the newer film")

        home()
        until { saved()[NEWER] == filed.path }

        assertEquals(mapOf(NEWER to filed.path), saved())
        assertEquals("the newer film", filed.readText())
        assertEquals(listOf(filed.name), filed.parentFile.list()!!.toList())
    }

    @Test
    fun `deleting the older one afterwards leaves the newer film and is no error`() = runBlocking {
        val store = JsonDownloadStore(list)
        store.holds(OLDER, at = filed)
        store.holds(NEWER, at = fetched)
        write(fetched, "the newer film")
        val home = home()
        until { saved()[NEWER] == filed.path }

        home.cancel(OLDER)
        home.retry(OLDER, oneOfMany = false)

        assertTrue("the newer film was deleted with the older one's id", filed.isFile)
        assertEquals("the newer film", filed.readText())
        assertEquals(listOf(NEWER), home.jobs().jobs.map { it.id })
    }

    @Test
    fun `deleting the newer one takes the film and leaves no row behind`() = runBlocking {
        val store = JsonDownloadStore(list)
        store.holds(OLDER, at = filed)
        store.holds(NEWER, at = fetched)
        write(fetched, "the newer film")
        val home = home()
        until { saved()[NEWER] == filed.path }

        home.cancel(NEWER)

        assertTrue("a file that should go stayed", !filed.exists())
        assertEquals(emptyList<String>(), home.jobs().jobs.map { it.id })
    }

    @Test
    fun `a film deleted while it was being moved is not left behind`() = runBlocking {
        val store = JsonDownloadStore(list)
        store.holds(NEWER, at = fetched)
        write(filed, "the newer film")
        store.remove(MediaItemId(NEWER))

        FiledPlaces(store, notes).save(setOf(MediaItemId(NEWER)), fetched, filed, "a film", scope)

        assertTrue("the film stayed with no record of it", !filed.exists())
        assertEquals(emptyMap<String, String>(), saved())
    }

    @Test
    fun `a film that is fetched again while it is being moved is not deleted`() = runBlocking {
        val store = JsonDownloadStore(list)
        write(filed, "the newer film")
        store.put(item(NEWER), DownloadState.Downloading(1, 2), audioOnly = false)

        FiledPlaces(store, notes).save(setOf(MediaItemId(NEWER)), fetched, filed, "a film", scope)

        assertEquals("the newer film", filed.readText())
    }

    @Test
    fun `a film whose row cannot be read is not deleted`() = runBlocking {
        JsonDownloadStore(list).holds(NEWER, at = fetched)
        list.writeText(list.readText().replace(Regex("\"playbackType\":\"\\w+\""), VIDEO))
        val store = JsonDownloadStore(list)
        assertEquals("a video with no address says nothing", null, store.request(MediaItemId(NEWER)))
        write(filed, "the newer film")

        FiledPlaces(store, notes).save(setOf(MediaItemId(NEWER)), fetched, filed, "a film", scope)

        assertEquals("the newer film", filed.readText())
    }

    @Test
    fun `a film whose row was written under an older id is not deleted`() = runBlocking {
        JsonDownloadStore(list).holds(NEWER, at = fetched)
        list.writeText(list.readText().replace(NEWER, "${WATCH_PREFIX}abcdefghijk"))
        val store = JsonDownloadStore(list)
        val id = store.observeRecords().first().single().item.item.id
        write(filed, "the newer film")

        FiledPlaces(store, notes).save(setOf(id), fetched, filed, "a film", scope)

        assertEquals("abcdefghijk", id.value)
        assertEquals("the newer film", filed.readText())
    }

    @Test
    fun `a film that is filed for nobody in particular is not deleted`() = runBlocking {
        write(filed, "the newer film")

        FiledPlaces(JsonDownloadStore(list), notes).save(emptySet(), fetched, filed, "a film", scope)

        assertEquals("the newer film", filed.readText())
    }

    @Test
    fun `a Jellyfin item at that path and a record at another path are left alone`() = runBlocking {
        val elsewhere = File(movies, "Another Film (2025)/Another Film (2025).mkv")
        val store = JsonDownloadStore(list)
        store.holds(JELLYFIN, at = filed)
        store.holds("torrent:other:1", at = elsewhere)
        store.holds(NEWER, at = fetched)
        write(fetched, "the newer film")

        start(store)
        until { saved()[NEWER] == filed.path }

        assertEquals(
            mapOf(JELLYFIN to filed.path, "torrent:other:1" to elsewhere.path, NEWER to filed.path),
            saved(),
        )
    }

    @Test
    fun `a stop after the move and before the older record went is finished at the next start`() = runBlocking {
        val store = JsonDownloadStore(list)
        store.holds(OLDER, at = filed)
        store.holds(NEWER, at = fetched)
        write(filed, "the newer film")
        notes.note(fetched.path, filed.path)

        start(store)
        until { saved()[NEWER] == filed.path && notes.pending().isEmpty() }

        assertEquals(mapOf(NEWER to filed.path), saved())
        assertEquals("the newer film", filed.readText())
    }

    @Test
    fun `a stop after the older record went and before the new place was saved is finished at the next start`() =
        runBlocking {
            val refused = AtomicInteger()
            val stopsHalfway = JsonDownloadStore(
                list,
                writeList = { file, text ->
                    if (NEWER in text && OLDER !in text && filed.path in text) {
                        refused.incrementAndGet()
                        throw IOException("stopped here")
                    }
                    file.writeTextReplacing(text)
                },
            )
            stopsHalfway.holds(NEWER, at = fetched)
            stopsHalfway.holds(OLDER, at = filed)
            write(fetched, "the newer film")

            start(stopsHalfway)
            until { refused.get() > 0 }
            assertEquals("only the newer one is on the list", mapOf(NEWER to fetched.path), saved())
            assertEquals(listOf(fetched.path to filed.path), notes.pending())

            start(JsonDownloadStore(list))
            until { saved()[NEWER] == filed.path }

            assertEquals(mapOf(NEWER to filed.path), saved())
            assertEquals("the newer film", filed.readText())
        }

    @Test
    fun `two records that shared the file that was moved both follow it`() = runBlocking {
        val store = JsonDownloadStore(list)
        store.holds(NEWER, at = fetched)
        store.holds("torrent:twin:1", at = fetched)
        write(filed, "the newer film")
        notes.note(fetched.path, filed.path)

        start(store)
        until { saved()[NEWER] == filed.path && notes.pending().isEmpty() }

        assertEquals(mapOf(NEWER to filed.path, "torrent:twin:1" to filed.path), saved())
    }

    private companion object {
        const val OLDER = "torrent:older:1"
        const val NEWER = "torrent:newer:1"
        const val JELLYFIN = "jellyfin:00000000000000000000000000000001"
        const val VIDEO = "\"playbackType\":\"VIDEO\""
    }
}
