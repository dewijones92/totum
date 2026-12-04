package com.dewijones92.totum.cli.serve

import com.dewijones92.totum.cli.serve.filing.FilePlan
import com.dewijones92.totum.cli.serve.filing.FolderLibrary
import com.dewijones92.totum.cli.serve.filing.Jellyfin
import com.dewijones92.totum.cli.serve.filing.LibraryFiler
import com.dewijones92.totum.cli.serve.filing.Shelf
import com.dewijones92.totum.cli.testsupport.OwnedScope
import com.dewijones92.totum.common.Breadcrumbs
import com.dewijones92.totum.common.HttpUrl
import com.dewijones92.totum.data.backup.toBackup
import com.dewijones92.totum.data.download.JsonDownloadStore
import com.dewijones92.totum.data.home.HomeJobRequest
import com.dewijones92.totum.data.home.HomeJobState
import com.dewijones92.totum.data.jellyfin.JellyfinItem
import com.dewijones92.totum.data.jellyfin.JellyfinKind
import com.dewijones92.totum.data.jellyfin.toPlayable
import com.dewijones92.totum.data.torrent.TorrentPlayables
import com.dewijones92.totum.domain.DownloadState
import com.dewijones92.totum.domain.MediaItem
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.PlayHandle
import com.dewijones92.totum.domain.PlayableItem
import com.dewijones92.totum.polite.Politeness
import kotlinx.coroutines.runBlocking
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files
import java.util.concurrent.CopyOnWriteArrayList

class HomeJellyfinDedupeTest {

    private val root = Files.createTempDirectory("home-dedupe").toFile()
    private val data = File(root, "data")
    private val downloads = File(root, "media/totum").apply { mkdirs() }
    private val movies = File(root, "media/videos/movies").apply { mkdirs() }
    private val series = File(root, "media/videos/series").apply { mkdirs() }
    private val scope = OwnedScope()
    private val streamed = CopyOnWriteArrayList<String>()
    private val jellyfinAsked = CopyOnWriteArrayList<String>()
    private var jellyfinReply: String? = null

    private val transport = Interceptor { chain ->
        val request = chain.request()
        streamed += "${request.method} ${request.url}"
        Response.Builder().request(request).protocol(Protocol.HTTP_1_1).code(503).message("no")
            .body("{}".toResponseBody("application/json".toMediaType())).build()
    }

    private val jellyfinTransport = Interceptor { chain ->
        val request = chain.request()
        jellyfinAsked += request.url.toString()
        val reply = jellyfinReply
        val builder = Response.Builder().request(request).protocol(Protocol.HTTP_1_1)
        if (reply == null) {
            builder.code(404).message("no").body("".toResponseBody("text/plain".toMediaType())).build()
        } else {
            builder.code(200).message("ok").body(reply.toResponseBody("application/json".toMediaType())).build()
        }
    }

    private val jellyfin = Jellyfin(
        OkHttpClient.Builder().addInterceptor(jellyfinTransport).build(),
        "http://jellyfin.test:8096",
        "key",
        mapOf(Shelf.MOVIES to "/data/movies", Shelf.SERIES to "/data/tvshows"),
    )

    private val filer = LibraryFiler(
        FolderLibrary(mapOf(Shelf.MOVIES to movies, Shelf.SERIES to series)),
        jellyfin,
        decide = { FilePlan(FilePlan.Action.LEAVE, "", "", it.name, "not filed in this test") },
    )

    @After
    fun clean() {
        try {
            scope.shutDown()
        } finally {
            root.deleteRecursively()
        }
    }

    private fun home() = HomeDownloads(
        data,
        downloads,
        scope,
        freeFloorBytes = 0,
        filer = filer,
        polite = Politeness(),
        transport = transport,
        clock = { nowMs },
    )

    private var nowMs = 1_000_000L

    private val itemId = java.util.UUID.randomUUID().toString()

    private fun jellyfinFilm(title: String = "A Made Up Film") = JellyfinItem(
        id = itemId,
        name = title,
        kind = JellyfinKind.MOVIE,
        year = 2026,
        container = "mkv",
    ).toPlayable(HttpUrl.of("https://totum.home/fetch/jellyfin/stream/$itemId.mkv"))

    private val torrent = PlayableItem(
        MediaItem(
            id = MediaItemId("torrent:abc:1"),
            sourceId = TorrentPlayables.SOURCE,
            title = "A Made Up Film",
            publishedAt = null,
            duration = null,
            author = "A.Made.Up.Film.2026.1080p.x265",
            mediaUrl = HttpUrl.of("http://gluetun:8090/stream/A.Made.Up.Film.2026.mkv?link=abc&index=1&play"),
        ),
        PlayHandle.Podcast(),
    )

    private fun libraryFile(name: String = "A.Made.Up.Film.2026.1080p.x265.mkv", content: String = "film bytes") =
        File(movies, "A Made Up Film (2026)/$name").apply {
            parentFile.mkdirs()
            writeText(content)
        }

    private fun jellyfinSays(jellyfinPath: String, size: Long? = null) {
        val sizeField = size?.let { ""","Size":$it""" }.orEmpty()
        jellyfinReply = """{"Items":[{"Id":"$itemId","Name":"A Made Up Film","Type":"Movie","Path":"$jellyfinPath",""" +
            """"MediaSources":[{"Id":"src1","Path":"$jellyfinPath"$sizeField}]}],"TotalRecordCount":1}"""
    }

    private fun seed(item: PlayableItem, path: String) = runBlocking {
        JsonDownloadStore(File(data, "downloads.json")).put(item, DownloadState.Downloaded(path), audioOnly = false)
    }

    private fun request(item: PlayableItem, audioOnly: Boolean = false) =
        HomeJobRequest(item.toBackup(), audioOnly = audioOnly)

    private fun storedRequest(id: String) = runBlocking {
        JsonDownloadStore(File(data, "downloads.json")).request(MediaItemId(id))
    }

    private fun copiesInDownloadFolder(): List<String> =
        downloads.list().orEmpty().filter { it.endsWith(".media") }

    private fun said(): List<String> =
        Breadcrumbs.snapshot().filter { "home dedupe" in it.message && itemId in it.message }.map { it.message }

    @Test
    fun `a Jellyfin item whose file a torrent job already holds starts no download`() = runBlocking {
        val held = libraryFile()
        seed(torrent, held.path)
        jellyfinSays("/data/movies/A Made Up Film (2026)/${held.name}")
        val home = home()

        val started = home.start(request(jellyfinFilm()))

        assertEquals(Started.Accepted("jellyfin:$itemId"), started)
        assertEquals("no request went anywhere near the stream", emptyList<String>(), streamed)
        assertEquals(listOf("torrent:abc:1", "jellyfin:$itemId").sorted(), home.jobs().jobs.map { it.id }.sorted())
        assertEquals("no copy in the download folder", emptyList<String>(), copiesInDownloadFolder())
        assertTrue(said().toString(), said().any { "jellyfin:$itemId" in it && "already held by torrent:abc:1" in it })
    }

    @Test
    fun `the two jobs for one file carry the same file key and are both done`() = runBlocking {
        val held = libraryFile()
        seed(torrent, held.path)
        jellyfinSays("/data/movies/A Made Up Film (2026)/${held.name}")
        val home = home()
        home.start(request(jellyfinFilm()))

        val jobs = home.jobs().jobs.associateBy { it.id }

        assertEquals(HomeJobState.DONE, jobs.getValue("jellyfin:$itemId").state)
        assertEquals(HomeJobState.DONE, jobs.getValue("torrent:abc:1").state)
        assertNotNull(jobs.getValue("torrent:abc:1").fileKey)
        assertEquals(jobs.getValue("torrent:abc:1").fileKey, jobs.getValue("jellyfin:$itemId").fileKey)
    }

    @Test
    fun `a Jellyfin item with no job yet is recorded as done on Jellyfin's own file with no copy`() = runBlocking {
        val file = libraryFile()
        jellyfinSays("/data/movies/A Made Up Film (2026)/${file.name}")
        val home = home()

        val started = home.start(request(jellyfinFilm()))

        assertEquals(Started.Accepted("jellyfin:$itemId"), started)
        assertEquals(emptyList<String>(), streamed)
        assertEquals(file.canonicalPath, home.fileOf("jellyfin:$itemId")?.canonicalPath)
        assertEquals(HomeJobState.DONE, home.jobs().jobs.single().state)
        assertEquals("no copy in the download folder", emptyList<String>(), copiesInDownloadFolder())
    }

    @Test
    fun `a Jellyfin file this Pi cannot see is downloaded as before`() = runBlocking {
        jellyfinSays("/somewhere/else/entirely/A.Made.Up.Film.2026.mkv")
        val home = home()

        home.start(request(jellyfinFilm()))
        val limit = System.currentTimeMillis() + WAIT_MS
        while (streamed.isEmpty() && System.currentTimeMillis() < limit) Thread.sleep(POLL_MS)

        assertTrue(
            "it was fetched from the stream: $streamed",
            streamed.any { it.startsWith("GET https://totum.home") }
        )
        assertTrue(said().toString(), said().any { "not on this Pi's disk" in it || "not under a library" in it })
    }

    @Test
    fun `a Jellyfin that does not answer is downloaded as before and the reason is logged`() = runBlocking {
        jellyfinReply = null
        val home = home()

        home.start(request(jellyfinFilm()))
        val limit = System.currentTimeMillis() + WAIT_MS
        while (streamed.isEmpty() && System.currentTimeMillis() < limit) Thread.sleep(POLL_MS)

        assertTrue(
            "it was fetched from the stream: $streamed",
            streamed.any { it.startsWith("GET https://totum.home") }
        )
        assertTrue(said().toString(), said().any { "not checked" in it })
    }

    @Test
    fun `a file Jellyfin names that is outside the library roots is never pointed at`() = runBlocking {
        File(root, "secret.mkv").writeText("not the library")
        jellyfinSays("/data/movies/../../../secret.mkv")
        val home = home()

        home.start(request(jellyfinFilm()))
        val limit = System.currentTimeMillis() + WAIT_MS
        while (streamed.isEmpty() && System.currentTimeMillis() < limit) Thread.sleep(POLL_MS)

        assertNull(home.fileOf("jellyfin:$itemId"))
        assertTrue("it fell back to downloading: $streamed", streamed.isNotEmpty())
    }

    @Test
    fun `when the path is not visible a job with the same size and name still holds the file`() = runBlocking {
        val held = libraryFile()
        seed(torrent, held.path)
        jellyfinSays("/elsewhere/mount/${held.name}", size = held.length())
        val home = home()

        val started = home.start(request(jellyfinFilm()))

        assertEquals(Started.Accepted("jellyfin:$itemId"), started)
        assertEquals(emptyList<String>(), streamed)
        assertEquals(held.canonicalPath, home.fileOf("jellyfin:$itemId")?.canonicalPath)
        assertTrue(said().toString(), said().any { "same size and name" in it })
    }

    @Test
    fun `when the path is not visible a different size is not the same file`() = runBlocking {
        val held = libraryFile()
        seed(torrent, held.path)
        jellyfinSays("/elsewhere/mount/${held.name}", size = held.length() + 1)
        val home = home()

        home.start(request(jellyfinFilm()))
        val limit = System.currentTimeMillis() + WAIT_MS
        while (streamed.isEmpty() && System.currentTimeMillis() < limit) Thread.sleep(POLL_MS)

        assertTrue("it was downloaded: $streamed", streamed.isNotEmpty())
    }

    @Test
    fun `deleting a job that points at a library file forgets the job and keeps the file`() = runBlocking {
        val file = libraryFile()
        jellyfinSays("/data/movies/A Made Up Film (2026)/${file.name}")
        val home = home()
        home.start(request(jellyfinFilm()))
        assertNotNull(home.fileOf("jellyfin:$itemId"))

        home.cancel("jellyfin:$itemId")

        assertTrue("the film is still in the library", file.isFile)
        assertEquals("film bytes", file.readText())
        assertNull(home.fileOf("jellyfin:$itemId"))
        assertTrue(home.jobs().jobs.isEmpty())
        assertTrue(said().toString(), said().any { "left" in it && "Jellyfin's own" in it })
    }

    @Test
    fun `deleting a job that points at a torrent's unfiled file in the download folder keeps that file`() =
        runBlocking {
            val unfiled = File(downloads, "A.Made.Up.Film.2026.1080p.x265.mkv").apply { writeText("film bytes") }
            seed(torrent, unfiled.path)
            jellyfinSays("/elsewhere/mount/${unfiled.name}", size = unfiled.length())
            val home = home()
            home.start(request(jellyfinFilm()))
            assertEquals(unfiled.canonicalPath, home.fileOf("jellyfin:$itemId")?.canonicalPath)

            home.cancel("jellyfin:$itemId")

            assertTrue("the torrent's file is not the pointer's to delete", unfiled.isFile)
            assertEquals(unfiled.canonicalPath, home.fileOf("torrent:abc:1")?.canonicalPath)
        }

    @Test
    fun `deleting the torrent job that holds the file deletes it as ADR 111 says, and the pointer is forgotten`() =
        runBlocking {
            val file = libraryFile()
            seed(torrent, file.path)
            jellyfinSays("/data/movies/A Made Up Film (2026)/${file.name}")
            val home = home()
            home.start(request(jellyfinFilm()))

            home.cancel("torrent:abc:1")

            assertFalse(file.exists())
            assertEquals(listOf("jellyfin:$itemId"), home.jobs().jobs.map { it.id })
            nowMs += FORGET_AFTER_MS
            assertTrue("the pointer to a gone file is forgotten", home.jobs().jobs.isEmpty())
        }

    @Test
    fun `a pointer whose library file has stayed gone for two minutes is forgotten when jobs are read`() =
        runBlocking {
            val file = libraryFile()
            jellyfinSays("/data/movies/A Made Up Film (2026)/${file.name}")
            val home = home()
            home.start(request(jellyfinFilm()))
            file.delete()

            assertEquals("the first look only notes it", listOf("jellyfin:$itemId"), home.jobs().jobs.map { it.id })
            nowMs += FORGET_AFTER_MS - 1
            assertEquals("a second look inside the window keeps it", 1, home.jobs().jobs.size)
            nowMs += 1

            assertTrue(home.jobs().jobs.isEmpty())
            assertNotEquals(emptyList<String>(), said())
        }

    @Test
    fun `a library file that comes back inside the window clears the note, so a later miss starts again`() =
        runBlocking {
            val file = libraryFile()
            jellyfinSays("/data/movies/A Made Up Film (2026)/${file.name}")
            val home = home()
            home.start(request(jellyfinFilm()))
            file.delete()
            assertEquals(1, home.jobs().jobs.size)
            nowMs += FORGET_AFTER_MS - 1
            file.writeText("film bytes")
            assertEquals(1, home.jobs().jobs.size)
            file.delete()
            nowMs += FORGET_AFTER_MS - 1

            assertEquals("the clock restarted when the file reappeared", 1, home.jobs().jobs.size)
        }

    @Test
    fun `an owned Jellyfin copy in the download folder is deleted like any download`() = runBlocking {
        val owned = File(downloads, "owned.media").apply { writeText("copied bytes") }
        seed(jellyfinFilm(), owned.path)
        val home = home()

        home.cancel("jellyfin:$itemId")

        assertFalse(owned.exists())
    }

    @Test
    fun `a request for an item the Pi already holds as its own copy leaves that copy tracked`() = runBlocking {
        val owned = File(downloads, "owned.media").apply { writeText("copied bytes") }
        seed(jellyfinFilm(), owned.path)
        val library = libraryFile()
        jellyfinSays("/data/movies/A Made Up Film (2026)/${library.name}")
        val home = home()

        val started = home.start(request(jellyfinFilm()))

        assertEquals(Started.Accepted("jellyfin:$itemId"), started)
        assertEquals(
            "the record still points at the Pi's own copy, so deleting the job deletes it",
            owned.canonicalPath,
            home.fileOf("jellyfin:$itemId")?.canonicalPath,
        )
        assertEquals("nothing was fetched again", emptyList<String>(), streamed)
        home.cancel("jellyfin:$itemId")
        assertFalse("the Pi's own copy is gone with its job", owned.exists())
        assertTrue("the library file is not ours", library.isFile)
        assertTrue(said().toString(), said().any { "own copy" in it })
    }

    @Test
    fun `a pointer at a library file records what was asked for, sound only included`() = runBlocking {
        val file = libraryFile()
        jellyfinSays("/data/movies/A Made Up Film (2026)/${file.name}")
        val home = home()

        home.start(request(jellyfinFilm(), audioOnly = true))

        assertEquals(true, storedRequest("jellyfin:$itemId")?.audioOnly)
        assertEquals(file.canonicalPath, home.fileOf("jellyfin:$itemId")?.canonicalPath)
    }

    @Test
    fun `a library whose folder has gone for a while does not make the Pi forget what it holds`() = runBlocking {
        val file = libraryFile()
        jellyfinSays("/data/movies/A Made Up Film (2026)/${file.name}")
        val home = home()
        home.start(request(jellyfinFilm()))
        assertNotNull(home.fileOf("jellyfin:$itemId"))
        val away = File(root, "media/videos/movies-away")
        assertTrue(movies.renameTo(away))

        assertEquals(listOf("jellyfin:$itemId"), home.jobs().jobs.map { it.id })
        assertEquals(listOf("jellyfin:$itemId"), home.jobs().jobs.map { it.id })

        assertTrue(away.renameTo(movies))
        assertEquals(file.canonicalPath, home.fileOf("jellyfin:$itemId")?.canonicalPath)
        assertTrue(said().toString(), said().any { "not forgotten" in it && "is not a folder" in it })
    }

    @Test
    fun `a library folder that is there but empty is an unmounted disk, not a library with nothing in it`() =
        runBlocking {
            val file = libraryFile()
            jellyfinSays("/data/movies/A Made Up Film (2026)/${file.name}")
            val home = home()
            home.start(request(jellyfinFilm()))
            file.parentFile.deleteRecursively()

            assertEquals(listOf("jellyfin:$itemId"), home.jobs().jobs.map { it.id })

            assertTrue(said().toString(), said().any { "not forgotten" in it && "is empty" in it })
        }

    private companion object {
        const val WAIT_MS = 10_000L
        const val POLL_MS = 50L
        const val FORGET_AFTER_MS = 120_000L
    }
}
