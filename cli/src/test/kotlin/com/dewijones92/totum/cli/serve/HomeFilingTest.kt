package com.dewijones92.totum.cli.serve

import com.dewijones92.totum.cli.serve.filing.FilePlan
import com.dewijones92.totum.cli.serve.filing.FolderLibrary
import com.dewijones92.totum.cli.serve.filing.LibraryFiler
import com.dewijones92.totum.cli.serve.filing.MoveJournal
import com.dewijones92.totum.cli.serve.filing.Shelf
import com.dewijones92.totum.cli.testsupport.OwnedScope
import com.dewijones92.totum.common.Breadcrumbs
import com.dewijones92.totum.common.HttpUrl
import com.dewijones92.totum.data.download.DownloadRecord
import com.dewijones92.totum.data.download.JsonDownloadStore
import com.dewijones92.totum.data.torrent.TorrentPlayables
import com.dewijones92.totum.domain.DownloadState
import com.dewijones92.totum.domain.MediaItem
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.PlayHandle
import com.dewijones92.totum.domain.PlayableItem
import com.dewijones92.totum.domain.SourceId
import com.dewijones92.totum.playback.cast.EmbeddedSubtitles
import com.dewijones92.totum.playback.cast.MediaTools
import com.dewijones92.totum.polite.Politeness
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

class HomeFilingTest {

    private val root = Files.createTempDirectory("home-filing").toFile()
    private val data = File(root, "data")
    private val downloads = File(root, "media/totum").apply { mkdirs() }
    private val movies = File(root, "media/videos/movies").apply { mkdirs() }
    private val series = File(root, "media/videos/series").apply { mkdirs() }
    private val scope = OwnedScope()
    private val asked = mutableListOf<Pair<String, String?>>()
    private val filer = LibraryFiler(
        FolderLibrary(mapOf(Shelf.MOVIES to movies, Shelf.SERIES to series)),
        null,
        decide = { r ->
            asked += r.name to r.from
            FilePlan(FilePlan.Action.MOVIE, "movies", "Toy Story 5 (2026)", "Toy Story 5 (2026).mkv", "a film")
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

    private fun item(id: String, source: SourceId, url: String) = PlayableItem(
        MediaItem(
            id = MediaItemId(id),
            sourceId = source,
            title = "Toy Story 5",
            publishedAt = null,
            duration = null,
            author = "Toy.Story.5.2026.1080p.x265.10bit",
            mediaUrl = HttpUrl.of(url),
        ),
        PlayHandle.Podcast(),
    )

    private val torrent = item(
        "torrent:abc:1",
        TorrentPlayables.SOURCE,
        "http://gluetun:8090/stream/Toy%20Story%205%20(2026)%20x265.mkv?link=abc&index=1&play",
    )

    private fun seed(item: PlayableItem, path: String, audioOnly: Boolean = false) = runBlocking {
        JsonDownloadStore(File(data, "downloads.json"))
            .put(item, DownloadState.Downloaded(path, audioOnly = audioOnly), audioOnly = audioOnly)
    }

    private fun youTube(id: String) = PlayableItem(
        MediaItem(
            id = MediaItemId(id),
            sourceId = SourceId("yt:channel"),
            title = "Muddy Puddles - Peppa Pig Full Episode",
            publishedAt = null,
            duration = null,
            author = "Peppa Pig - Official Channel",
        ),
        PlayHandle.Video(HttpUrl.of("https://www.youtube.com/watch?v=$id")),
    )

    private fun home(mediaTools: MediaTools? = null) = HomeDownloads(
        data,
        downloads,
        scope,
        freeFloorBytes = 0,
        filer = filer,
        polite = Politeness(),
        mediaTools = mediaTools,
    )

    private fun fakeMediaTools(runs: File): MediaTools {
        val bin = File(root, "bin").apply { mkdirs() }
        val ffprobe = File(bin, "ffprobe").apply {
            writeText("#!/bin/bash\necho '2,subrip,eng'\necho '3,subrip,fre'\n")
            setExecutable(true)
        }
        val ffmpeg = File(bin, "ffmpeg").apply {
            writeText(
                """
                #!/bin/bash
                echo run >> "${runs.path}"
                args=("${'$'}@")
                i=0
                while [ "${'$'}i" -lt "${'$'}{#args[@]}" ]; do
                  if [ "${'$'}{args[${'$'}i]}" = "-f" ]; then
                    out="${'$'}{args[${'$'}((i+2))]}"
                    printf '1\n00:00:01,500 --> 00:00:02,000\nHi\n' > "${'$'}out"
                  fi
                  i=${'$'}((i+1))
                done
                """.trimIndent() + "\n",
            )
            setExecutable(true)
        }
        return MediaTools(ffmpeg, ffprobe, File(root, "cast-cache"), File(root, "cast-keep"))
    }

    private suspend fun until(what: String, check: suspend () -> Boolean) = withTimeout(10_000) {
        while (!check()) delay(50)
        what
    }

    @Test
    fun `a finished torrent is filed into the library and its record follows it`() = runBlocking {
        seed(torrent, File(downloads, "abc.media").apply { writeText("film") }.path)
        val home = home()
        val filed = File(movies, "Toy Story 5 (2026)/Toy Story 5 (2026).mkv")
        until("filed") { home.fileOf("torrent:abc:1")?.canonicalPath == filed.canonicalPath }
        assertEquals("film", filed.readText())
        assertEquals(listOf("Toy Story 5 (2026) x265.mkv" to "Toy.Story.5.2026.1080p.x265.10bit"), asked)
        assertTrue(home.jobs().jobs.single().bytes == 4L)
    }

    @Test
    fun `the job record says where it was filed and why`() = runBlocking {
        seed(torrent, File(downloads, "abc.media").apply { writeText("film") }.path)
        val home = home()
        val filed = File(movies, "Toy Story 5 (2026)/Toy Story 5 (2026).mkv")
        until("filed") { home.fileOf("torrent:abc:1")?.canonicalPath == filed.canonicalPath }

        val saved = File(data, "downloads.json").readText()

        assertTrue(saved, "MOVIE movies/Toy Story 5 (2026): a film" in saved)
    }

    @Test
    fun `a file the filer leaves is recorded as left, with why`() = runBlocking {
        val leaving = LibraryFiler(
            FolderLibrary(mapOf(Shelf.MOVIES to movies, Shelf.SERIES to series)),
            null,
            decide = { FilePlan(FilePlan.Action.LEAVE, "", "", it.name, "an extra") },
        )
        val file = File(downloads, "abc.media").apply { writeText("film") }
        val store = JsonDownloadStore(File(data, "downloads.json"))
        store.put(torrent, DownloadState.Downloaded(file.path), audioOnly = false)
        val records = flowOf(listOf(DownloadRecord(torrent, DownloadState.Downloaded(file.path))))

        HomeFiling(store, downloads, leaving).start(scope, records)
        until("the note") { File(data, "downloads.json").readText().contains("left where it was") }

        assertTrue(File(data, "downloads.json").readText().contains("the brain said leave it: an extra"))
        assertTrue(file.isFile)
    }

    @Test
    fun `a tidy-up journal points the records of moved files at where they went, once`() = runBlocking {
        val now = File(series, "Show/Season 01/Show.S01E01.mkv").apply {
            parentFile.mkdirs()
            writeText("episode")
        }
        val before = "/library/series/Show.S01.720p-X/Show.S01E01.mkv"
        seed(torrent, before)
        val journal = MoveJournal.inDataDir(data)
        journal.append(listOf(before to now.canonicalPath))
        val home = home()

        until("the record follows the file") { home.fileOf("torrent:abc:1")?.canonicalPath == now.canonicalPath }

        assertTrue(journal.pending().isEmpty())
        assertTrue(data.list()!!.any { it.startsWith("library-moves.applied-") })
        assertTrue(File(data, "downloads.json").readText().contains("moved by library tidy-shows"))
    }

    @Test
    fun `a YouTube video is offered to the filer by its title and channel, a sound-only copy is not`() = runBlocking {
        seed(youTube("aaaaaaaaaaa"), File(downloads, "aaaaaaaaaaa.mkv").apply { writeText("pig") }.path)
        seed(
            youTube("bbbbbbbbbbb"),
            File(downloads, "bbbbbbbbbbb.m4a").apply { writeText("oink") }.path,
            audioOnly = true
        )
        val home = home()
        until("asked") { asked.isNotEmpty() }
        delay(300)
        assertEquals(
            listOf("Muddy Puddles - Peppa Pig Full Episode.mkv" to "YouTube channel: Peppa Pig - Official Channel"),
            asked,
        )
        assertEquals(File(downloads, "bbbbbbbbbbb.m4a").canonicalPath, home.fileOf("bbbbbbbbbbb")?.canonicalPath)
    }

    @Test
    fun `podcast episodes are not filed`() = runBlocking {
        val episode = item("ep1", SourceId("feed"), "http://example.com/stream/ep.mp3")
        val file = File(downloads, "ep1.media").apply { writeText("talk") }
        seed(episode, file.path)
        val home = home()
        delay(500)
        assertEquals(file.canonicalPath, home.fileOf("ep1")?.canonicalPath)
        assertTrue(asked.isEmpty())
    }

    @Test
    fun `a record whose file moved with its folder is pointed at where it is now`() = runBlocking {
        val podcast = item("ep2", SourceId("feed"), "http://example.com/ep2.mp3")
        val file = File(downloads, "ep2.media").apply { writeText("talk") }
        seed(podcast, "/downloads/ep2.media")
        val home = home()
        until("relocated") { home.fileOf("ep2")?.canonicalPath == file.canonicalPath }
        Unit
    }

    @Test
    fun `a record the store cannot write is logged and filing carries on with the next one`() = runBlocking {
        val notADirectory = File(root, "not-a-directory").apply { writeText("a file where the data folder should be") }
        val unwritable = JsonDownloadStore(File(notADirectory, "downloads.json"))
        val moved = item("ep3", SourceId("feed"), "http://example.com/ep3.mp3")
        File(downloads, "ep3.media").writeText("talk")
        val finished = File(downloads, "abc.media").apply { writeText("film") }
        val records = flowOf(
            listOf(
                DownloadRecord(moved, DownloadState.Downloaded("/downloads/ep3.media")),
                DownloadRecord(torrent, DownloadState.Downloaded(finished.path)),
            ),
        )

        HomeFiling(unwritable, downloads, filer).start(scope, records)
        until("filing to carry on past the failed write") { asked.isNotEmpty() || scope.uncaught.isNotEmpty() }

        assertEquals(emptyList<Throwable>(), scope.uncaught)
        assertEquals(listOf("Toy Story 5 (2026) x265.mkv" to "Toy.Story.5.2026.1080p.x265.10bit"), asked)
        val said = Breadcrumbs.snapshot().filter { it.tag == "filing" }.map { it.message }
        assertTrue(said.toString(), said.any { "ep3" in it && "filing carries on" in it })
        assertTrue(said.toString(), said.any { "torrent:abc:1" in it && "filing carries on" in it })
    }

    @Test
    fun `a film downloaded again after it was filed is filed again`() = runBlocking {
        val records = MutableStateFlow(listOf(DownloadRecord(torrent, DownloadState.Downloaded(fresh("first").path))))
        HomeFiling(JsonDownloadStore(File(data, "downloads.json")), downloads, filer).start(scope, records)
        until("the first copy to be offered to the filer") { asked.size == 1 }

        val filed = File(movies, "Toy Story 5 (2026)/Toy Story 5 (2026).mkv")
        records.value = listOf(DownloadRecord(torrent, DownloadState.Downloaded(filed.path)))
        delay(300)
        records.value = listOf(DownloadRecord(torrent, DownloadState.Downloaded(fresh("second").path)))
        delay(600)

        assertEquals("the second download was never offered to the filer: $asked", 2, asked.size)
    }

    private fun fresh(text: String) = File(downloads, "abc.media").apply { writeText(text) }

    @Test
    fun `after filing a finished torrent, its embedded subtitles are pre-extracted once for the TV`() = runBlocking {
        val runs = File(root, "ffmpeg-runs")
        val mediaTools = fakeMediaTools(runs)
        val raw = File(downloads, "abc.media").apply { writeText("film") }
        seed(torrent, raw.path)
        val home = home(mediaTools)
        val filed = File(movies, "Toy Story 5 (2026)/Toy Story 5 (2026).mkv")

        until("filed") { home.fileOf("torrent:abc:1")?.canonicalPath == filed.canonicalPath }
        until("subtitles pre-extracted") { EmbeddedSubtitles.isDone(mediaTools, filed) }

        assertFalse(EmbeddedSubtitles.isDone(mediaTools, raw))
        assertEquals(1, runs.readLines().size)
    }

    @Test
    fun `an already-filed torrent has its embedded subtitles pre-extracted on startup`() = runBlocking {
        val runs = File(root, "ffmpeg-runs-existing")
        val mediaTools = fakeMediaTools(runs)
        val filed = File(movies, "Old Film (2025)/Old Film (2025).mkv").apply {
            parentFile.mkdirs()
            writeText("film")
        }
        seed(torrent, filed.path)
        home(mediaTools)

        until("existing film subtitles pre-extracted") { EmbeddedSubtitles.isDone(mediaTools, filed) }

        assertEquals(1, runs.readLines().size)
    }
}
