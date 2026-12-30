package com.dewijones92.totum.kept

import com.dewijones92.totum.common.HttpUrl
import com.dewijones92.totum.data.queue.QueueGroup
import com.dewijones92.totum.data.radio.RadioSource
import com.dewijones92.totum.data.radio.RadioSources
import com.dewijones92.totum.domain.MediaItem
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.SourceId
import com.dewijones92.totum.downloads.home.HomeAhead
import com.dewijones92.totum.innertube.music.MusicAlbum
import com.dewijones92.totum.innertube.music.MusicReleaseKind
import com.dewijones92.totum.innertube.music.RadioSeed
import com.dewijones92.totum.innertube.music.fake.FakeYouTubeMusicCatalogue
import com.dewijones92.totum.music.AlbumYears
import com.dewijones92.totum.music.RadioFile
import com.dewijones92.totum.music.RadioStation
import com.dewijones92.totum.playback.NoOpPlaybackProgressStore
import com.dewijones92.totum.queue.GroupDownload
import com.dewijones92.totum.queue.GroupDownloads
import com.dewijones92.totum.queue.RandomStarts
import com.dewijones92.totum.uploads.FileUploadsStore
import com.dewijones92.totum.uploads.UploadsState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/** Each small file of the app, with its text as versions up to 30 December 2026 wrote it. */
class SmallFilesAreKeptSafelyTest {

    @get:Rule
    val folder = TemporaryFolder()

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)

    @After
    fun stop() = scope.cancel()

    private class Case(
        val name: String,
        val before: String,
        val holds: Any?,
        val damaged: String,
        val read: suspend (File) -> Any?,
        val change: suspend (File) -> Unit,
    )

    private val cases = listOf(
        Case(
            name = "random starts",
            before = "video:a\t61000\nvideo:b\t-1\n",
            holds = listOf(61_000L, 0L, null),
            damaged = "video:a\t61000\nvid",
            read = { file -> randomStarts(file).let { all -> listOf("a", "b", "c").map { all.peek(id(it)) } } },
            change = { randomStarts(it).assign(listOf(item("c")), "a test", atRandom = false) },
        ),
        Case(
            name = "group downloads",
            before = "album:x\tYES\nshuffle:channel:y\tNO\n",
            holds = mapOf("album:x" to GroupDownload.YES, "shuffle:channel:y" to GroupDownload.NO),
            damaged = "album:x\tYES\nshuffle:ch",
            read = { groupDownloads(it).choices.value },
            change = { groupDownloads(it).choose("album:z", GroupDownload.ASK, "a test") },
        ),
        Case(
            name = "home ahead",
            before = "album:x\t3\n",
            holds = mapOf("album:x" to 3),
            damaged = "album:x\t",
            read = { homeAhead(it).keep.value },
            change = { homeAhead(it).choose("album:z", 5, "a test") },
        ),
        Case(
            name = "album years",
            before = "MPREb_x\t1973\nMPREb_y\t\n",
            holds = mapOf("MPREb_x" to "1973", "MPREb_y" to ""),
            damaged = "MPREb_x\t1973\nMP",
            read = { albumYears(it).known.value },
            change = { albumYears(it).want(ALBUM.browseId) },
        ),
        Case(
            name = "the radio",
            before = RADIO,
            holds = listOf("radio:one", "Made Up Station", setOf("v1", "v2")),
            damaged = "v0\nRDAMVMv0\n\nradio:one",
            read = { file -> RadioFile(file).read()?.let { listOf(it.group.id, it.group.title, it.offered) } },
            change = { RadioFile(it).save(STATION) },
        ),
        Case(
            name = "uploads",
            before = """{"groups":{},"inboxSeen":{"yt:UC1":["video:a"]}}""",
            holds = UploadsState(inboxSeen = mapOf("yt:UC1" to listOf("video:a"))),
            damaged = """{"groups":{},"inboxSeen":{"yt:U""",
            read = { FileUploadsStore(it).load() },
            change = { FileUploadsStore(it).save(UploadsState(inboxSeen = mapOf("yt:UC2" to emptyList()))) },
        ),
        Case(
            name = "facts",
            before = """{"video:a":"61000"}""",
            holds = "61000",
            damaged = """{"video:a":"61""",
            read = { KeptFacts(it, "facts", "test").get("video:a") },
            change = { KeptFacts(it, "facts", "test").put(mapOf("video:b" to "5")) },
        ),
    )

    private fun randomStarts(file: File) =
        RandomStarts(NoOpPlaybackProgressStore, file, scope, io = Dispatchers.Unconfined)

    private fun groupDownloads(file: File) = GroupDownloads(file, scope, Dispatchers.Unconfined)

    private fun homeAhead(file: File) = HomeAhead(file, scope, Dispatchers.Unconfined)

    private fun albumYears(file: File) =
        AlbumYears(FakeYouTubeMusicCatalogue(albumsById = mapOf(ALBUM.browseId to ALBUM)), scope, file)

    private fun id(name: String) = MediaItemId("video:$name")

    private fun item(name: String) = MediaItem(
        id = id(name),
        sourceId = SourceId("s"),
        title = name,
        publishedAt = null,
        duration = null,
        mediaUrl = HttpUrl.of("https://example.com/$name.mp3"),
    )

    private fun fileOf(case: Case, text: String) =
        File(folder.root, case.name.replace(' ', '-')).apply { writeText(text) }

    private fun File.awaitOther(text: String, case: Case) {
        val until = System.nanoTime() + SOON_NS
        while (readText() == text) {
            assertTrue("${case.name} was not written", System.nanoTime() < until)
            Thread.sleep(10)
        }
    }

    @Test
    fun `a file from before is read as it was`() = runBlocking {
        cases.forEach { case -> assertEquals(case.name, case.holds, case.read(fileOf(case, case.before))) }
    }

    @Test
    fun `a damaged file is kept aside before anything is written over it`() = runBlocking {
        cases.forEach { case ->
            val file = fileOf(case, case.damaged)
            case.read(file)
            case.change(file)
            file.awaitOther(case.damaged, case)
            val aside = folder.root.listFiles().orEmpty().filter { it.name.startsWith("${file.name}.unreadable-") }
            assertEquals(case.name, listOf(case.damaged), aside.map { it.readText() })
        }
    }

    @Test
    fun `the old file is whole until the new one takes its place`() = runBlocking {
        cases.forEach { case ->
            val file = fileOf(case, case.before)
            file.inputStream().use { old ->
                case.change(file)
                file.awaitOther(case.before, case)
                assertEquals(case.name, case.before, old.readBytes().toString(Charsets.UTF_8))
            }
        }
    }

    private companion object {
        const val SOON_NS = 10_000_000_000L
        val RADIO = (listOf("v0", "RDAMVMv0", "", "radio:one", "Made Up Station", "next", "v1,v2") + List(11) { "" })
            .joinToString("\n")
        val STATION = RadioStation(
            QueueGroup("radio:two", "Another Station"),
            RadioSources(RadioSource(RadioSeed.forSong("v9"))),
            offered = setOf("v9"),
        )
        val ALBUM = MusicAlbum(
            "MPREb_z", "Fuente y caldera", "Pipo de Losía", null, "1974", MusicReleaseKind.ALBUM,
            null, null, null, null, emptyList(),
        )
    }
}
