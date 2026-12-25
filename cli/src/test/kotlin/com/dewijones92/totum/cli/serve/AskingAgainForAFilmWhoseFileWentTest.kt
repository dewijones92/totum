package com.dewijones92.totum.cli.serve

import com.dewijones92.totum.cli.serve.filing.FilePlan
import com.dewijones92.totum.cli.serve.filing.FolderLibrary
import com.dewijones92.totum.cli.serve.filing.Jellyfin
import com.dewijones92.totum.cli.serve.filing.LibraryFiler
import com.dewijones92.totum.cli.serve.filing.Shelf
import com.dewijones92.totum.cli.testsupport.OwnedScope
import com.dewijones92.totum.common.HttpUrl
import com.dewijones92.totum.data.backup.toBackup
import com.dewijones92.totum.data.download.JsonDownloadStore
import com.dewijones92.totum.data.home.HomeJobRequest
import com.dewijones92.totum.data.home.HomeJobState
import com.dewijones92.totum.data.torrent.TorrentPlayables
import com.dewijones92.totum.domain.DownloadState
import com.dewijones92.totum.domain.MediaItem
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.PlayHandle
import com.dewijones92.totum.domain.PlayableItem
import com.dewijones92.totum.polite.Politeness
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files
import java.time.Instant
import java.util.concurrent.CopyOnWriteArrayList

class AskingAgainForAFilmWhoseFileWentTest {

    private val root = Files.createTempDirectory("asked-again").toFile().canonicalFile
    private val data = File(root, "data").apply { mkdirs() }
    private val list = File(data, "downloads.json")
    private val downloads = File(root, "media/totum").apply { mkdirs() }
    private val movies = File(root, "media/videos/movies").apply { mkdirs() }
    private val series = File(root, "media/videos/series").apply { mkdirs() }
    private val scope = OwnedScope()
    private var nowMs = 1_000_000L

    private val reached = CopyOnWriteArrayList<String>()

    private fun answering(code: Int) = Interceptor { chain ->
        reached += chain.request().url.host
        Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).code(code).message("no")
            .body("{}".toResponseBody("application/json".toMediaType())).build()
    }

    private val jellyfin = Jellyfin(
        OkHttpClient.Builder().addInterceptor(answering(404)).build(),
        "http://jellyfin.test:8096",
        "key",
        mapOf(Shelf.MOVIES to "/data/movies", Shelf.SERIES to "/data/tvshows"),
    )

    private fun home(floor: Long = 0, withJellyfin: Boolean = true) = HomeDownloads(
        data,
        downloads,
        scope,
        freeFloorBytes = floor,
        filer = LibraryFiler(
            FolderLibrary(mapOf(Shelf.MOVIES to movies, Shelf.SERIES to series)),
            jellyfin.takeIf { withJellyfin },
            decide = { FilePlan(FilePlan.Action.LEAVE, "", "", it.name, "not filed in this test") },
        ),
        polite = Politeness(),
        transport = answering(503),
        clock = { nowMs },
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
            mediaUrl = HttpUrl.of("http://gluetun:8090/stream/A.Made.Up.Film.2026.mkv?link=abc&index=1&play"),
        ),
        PlayHandle.Podcast(),
    )

    private fun ask(id: String = ASKED, byHand: Boolean = true, audioOnly: Boolean = false) =
        HomeJobRequest(item(id).toBackup(), audioOnly = audioOnly, byHand = byHand)

    private fun film(name: String) = File(movies, "$name/$name.mkv").apply {
        parentFile.mkdirs()
        writeText("the bytes of $name")
    }

    private fun held(id: String, at: File, day: Long, soundOnly: Boolean = false) = runBlocking {
        JsonDownloadStore(list, now = { Instant.ofEpochSecond(day * 86_400) })
            .put(item(id), DownloadState.Downloaded(at.path, audioOnly = soundOnly), audioOnly = soundOnly)
    }

    private suspend fun HomeDownloads.stateOf(id: String): HomeJobState? =
        jobs().jobs.firstOrNull { it.id == id }?.state

    private suspend fun HomeDownloads.assertFetching(id: String = ASKED) {
        assertTrue("it still reads as done", stateOf(id) != HomeJobState.DONE)
        withTimeout(10_000) { while (stateOf(id) == null) delay(20) }
        assertTrue("it reads as done again", stateOf(id) != HomeJobState.DONE)
    }

    private suspend fun HomeDownloads.assertStillHeld(id: String = ASKED) =
        assertEquals(HomeJobState.DONE, stateOf(id))

    private fun goneFilm() = film("Asked").also {
        held(ASKED, it, day = 2)
        it.delete()
    }

    @Test
    fun `a film that has been missing for two minutes is fetched when a person asks for it again`() = runBlocking {
        goneFilm()
        val home = home()
        home.assertStillHeld()
        nowMs += TWO_MINUTES

        assertEquals(Started.Accepted(ASKED), home.start(ask()))

        home.assertFetching()
    }

    @Test
    fun `a film missed only now is refused with the reason, and the same ask two minutes later fetches it`() =
        runBlocking {
            goneFilm()
            val home = home()

            assertEquals(Started.Refused(JellyfinHolds.JUST_MISSED), home.start(ask()))
            nowMs += TWO_MINUTES - 1
            assertEquals(Started.Refused(JellyfinHolds.JUST_MISSED), home.start(ask()))
            nowMs += 1
            assertEquals(Started.Accepted(ASKED), home.start(ask()))

            home.assertFetching()
        }

    @Test
    fun `an ask nobody made by hand is answered from the record as before`() = runBlocking {
        goneFilm()
        val home = home()
        home.assertStillHeld()
        nowMs += TWO_MINUTES

        assertEquals(Started.Accepted(ASKED), home.start(ask(byHand = false)))

        home.assertStillHeld()
    }

    @Test
    fun `a phone too old to say who asked is answered from the record as before`() = runBlocking {
        goneFilm()
        val home = home()
        home.assertStillHeld()
        nowMs += TWO_MINUTES
        val sent = Json.encodeToJsonElement(HomeJobRequest.serializer(), ask()).jsonObject
        assertTrue("byHand" in sent)
        val fromAnOldPhone = Json.decodeFromJsonElement(HomeJobRequest.serializer(), JsonObject(sent - "byHand"))

        assertEquals(Started.Accepted(ASKED), home.start(fromAnOldPhone))

        home.assertStillHeld()
    }

    @Test
    fun `with the disk away keep-ahead starts nothing and a person is told`() = runBlocking {
        held(ASKED, film("Asked"), day = 2)
        val home = home()
        assertTrue(movies.renameTo(File(root, "media/away")))

        repeat(2) {
            assertEquals(Started.Accepted(ASKED), home.start(ask(byHand = false)))
            assertEquals(Started.Refused(JellyfinHolds.DISK_AWAY), home.start(ask()))
            home.assertStillHeld()
            nowMs += TWO_MINUTES
        }
    }

    @Test
    fun `an empty mount point is a disk that is away`() = runBlocking {
        held(ASKED, film("Asked"), day = 2)
        val home = home()
        movies.listFiles()!!.forEach { it.deleteRecursively() }
        home.assertStillHeld()
        nowMs += TWO_MINUTES

        assertEquals(Started.Accepted(ASKED), home.start(ask(byHand = false)))
        assertEquals(Started.Refused(JellyfinHolds.DISK_AWAY), home.start(ask()))

        home.assertStillHeld()
    }

    @Test
    fun `a mount point holding only a film filed while the disk was away does not pass for the disk`() = runBlocking {
        held(OLDER, film("Older").also { it.delete() }, day = 1)
        goneFilm()
        held(NEWER, film("Newer"), day = 3)
        val home = home()
        home.assertStillHeld()
        nowMs += TWO_MINUTES

        assertEquals(Started.Refused(JellyfinHolds.DISK_AWAY), home.start(ask()))

        home.assertStillHeld()
    }

    @Test
    fun `an older film that is really there shows the disk is there`() = runBlocking {
        held(OLDER, film("Older"), day = 1)
        goneFilm()
        val home = home()
        home.assertStillHeld()
        nowMs += TWO_MINUTES

        assertEquals(Started.Accepted(ASKED), home.start(ask()))

        home.assertFetching()
        home.assertStillHeld(OLDER)
    }

    @Test
    fun `a second record of the same missing file says nothing about the disk`() = runBlocking {
        val gone = goneFilm()
        held(JELLYFIN, gone, day = 1)
        val home = home()
        home.assertStillHeld()
        nowMs += TWO_MINUTES

        assertEquals(Started.Accepted(ASKED), home.start(ask()))

        home.assertFetching()
    }

    @Test
    fun `of a torrent's two files only the one that went is fetched again`() = runBlocking {
        held(OLDER, film("Older"), day = 1)
        goneFilm()
        val home = home()
        home.assertStillHeld()
        nowMs += TWO_MINUTES

        assertEquals(Started.Accepted(OLDER), home.start(ask(OLDER)))
        assertEquals(Started.Accepted(ASKED), home.start(ask(ASKED)))

        home.assertStillHeld(OLDER)
        home.assertFetching(ASKED)
    }

    @Test
    fun `a full disk refuses only what would really be fetched, and the refused one keeps its row`() = runBlocking {
        held(OLDER, film("Older"), day = 1)
        goneFilm()
        val home = home(floor = Long.MAX_VALUE)
        home.assertStillHeld()
        nowMs += TWO_MINUTES

        assertEquals(Started.Accepted(OLDER), home.start(ask(OLDER)))
        assertTrue((home.start(ask(ASKED)) as Started.Refused).why.startsWith("❌ Not enough space"))
        assertTrue("as before", home.start(ask(OLDER, byHand = false)) is Started.Refused)

        home.assertStillHeld(ASKED)
    }

    @Test
    fun `sound held and the picture asked for is fetched as before, with no word about the missing file`() =
        runBlocking {
            film("Asked").also {
                held(ASKED, it, day = 2, soundOnly = true)
                it.delete()
            }
            val home = home()

            assertEquals(Started.Accepted(ASKED), home.start(ask()))

            withTimeout(10_000) { while ("gluetun" !in reached) delay(20) }
        }

    @Test
    fun `without Jellyfin nobody knows the library, so the record answers as before`() = runBlocking {
        goneFilm()
        val home = home(withJellyfin = false)
        home.assertStillHeld()
        nowMs += TWO_MINUTES

        assertEquals(Started.Accepted(ASKED), home.start(ask()))

        home.assertStillHeld()
    }

    @Test
    fun `reading the list never forgets a film the Pi fetched itself, however long it is missing`() = runBlocking {
        goneFilm()
        val home = home()

        repeat(3) {
            home.assertStillHeld()
            nowMs += TWO_MINUTES
        }
    }

    @Test
    fun `a Jellyfin item is forgotten exactly as before, whatever else is missing and whoever asks`() = runBlocking {
        held(OLDER, film("Older").also { it.delete() }, day = 1)
        held(JELLYFIN, film("Asked").also { it.delete() }, day = 2)
        val home = home()

        assertEquals(Started.Refused(JellyfinHolds.JUST_MISSED), home.start(ask(JELLYFIN)))
        nowMs += TWO_MINUTES / 2
        assertEquals("the first look at the list", HomeJobState.DONE, home.stateOf(JELLYFIN))
        nowMs += TWO_MINUTES - 1
        assertEquals("the ask did not start the two minutes", HomeJobState.DONE, home.stateOf(JELLYFIN))
        nowMs += 1

        assertEquals(null, home.stateOf(JELLYFIN))
        home.assertStillHeld(OLDER)
    }

    private companion object {
        const val OLDER = "torrent:abc:1"
        const val ASKED = "torrent:abc:2"
        const val NEWER = "torrent:def:1"
        const val JELLYFIN = "jellyfin:01234567-89ab-cdef-0123-456789abcdef"
        const val TWO_MINUTES = 120_000L
    }
}
