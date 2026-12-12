package com.dewijones92.totum.data.phone

import com.dewijones92.totum.common.Breadcrumbs
import com.dewijones92.totum.domain.MediaContentKind
import com.dewijones92.totum.domain.PhoneMediaIds
import com.dewijones92.totum.domain.PhoneMediaKind
import com.dewijones92.totum.domain.PlayHandle
import com.dewijones92.totum.domain.isOnThisPhone
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PickedFilesTest {

    private class FakeLocator(
        private val answers: Map<String, Located> = emptyMap(),
        private val unreadable: Set<String> = emptySet(),
        private val grantsKept: Boolean = true,
    ) : PickedFileLocator {
        val located = mutableListOf<Pair<String, PhoneMediaKind>>()
        val kept = mutableListOf<String>()

        override suspend fun locate(file: PickedFile, kind: PhoneMediaKind): Located {
            located += file.uri to kind
            return answers[file.uri] ?: Located.Nowhere("no answer for ${file.uri}")
        }

        override fun canRead(path: String): Boolean = path !in unreadable

        override fun keepAccess(file: PickedFile): Boolean {
            kept += file.uri
            return grantsKept
        }
    }

    private fun song(uri: String = "content://picker/song") =
        PickedFile(uri, "Five Hungry Ants.m4a", "audio/mp4", 1_234L)

    private fun row(id: Long = 7, path: String = "/storage/emulated/0/Music/ants.m4a") = PhoneMediaRow(
        id = id,
        data = path,
        title = "Five Hungry Ants",
        displayName = "ants.m4a",
        durationMs = 95_000,
        mimeType = "audio/mp4",
        sizeBytes = 1_234,
        artist = "Kids Songs",
        album = "<unknown>",
        isMusic = true,
    )

    private fun inLibrary() = Located.InMediaStore(row(), "content://media/external/audio/media/7")

    @Test
    fun `a song the media library knows becomes a phone audio item carrying its real path`() = runTest {
        val locator = FakeLocator(mapOf("content://picker/song" to inLibrary()))

        val result = PickedFiles(locator).add(listOf(song()), via = "picker")

        val item = result.single() as Added.Item
        val playable = item.playable
        assertTrue(playable.item.id.isOnThisPhone)
        assertEquals(PhoneMediaKind.AUDIO, PhoneMediaIds.parse(playable.item.id.value)?.first)
        assertEquals(
            "/storage/emulated/0/Music/ants.m4a",
            PhoneMediaIds.pathOf(PhoneMediaIds.parse(playable.item.id.value)!!.second),
        )
        assertEquals("Five Hungry Ants", playable.item.title)
        assertEquals("Kids Songs", playable.item.author)
        assertEquals(MediaContentKind.MUSIC, playable.item.contentKind)
        assertEquals(PlayHandle.Podcast(localPath = "/storage/emulated/0/Music/ants.m4a"), playable.handle)
    }

    @Test
    fun `the same item is made as the On this phone list makes for that row`() = runTest {
        val locator = FakeLocator(mapOf("content://picker/song" to inLibrary()))

        val picked = (PickedFiles(locator).add(listOf(song()), "picker").single() as Added.Item).playable

        val listed = row().toEntry(PhoneMediaKind.AUDIO, "content://media/external/audio/media/7")!!
        assertEquals(listed.id, picked.item.id)
    }

    @Test
    fun `a video is played from its file as a local video`() = runTest {
        val file = PickedFile("content://picker/clip", "clip.mp4", "video/mp4", 9_999L)
        val clip = PhoneMediaRow(
            id = 3,
            data = "/storage/emulated/0/Movies/clip.mp4",
            title = "clip",
            displayName = "clip.mp4"
        )
        val locator = FakeLocator(
            mapOf(file.uri to Located.InMediaStore(clip, "content://media/external/video/media/3"))
        )

        val item = PickedFiles(locator).add(listOf(file), "picker").single() as Added.Item

        assertEquals(PlayHandle.LocalVideo("/storage/emulated/0/Movies/clip.mp4"), item.playable.handle)
        assertEquals(listOf(file.uri to PhoneMediaKind.VIDEO), locator.located)
    }

    @Test
    fun `a file the library has not indexed is built from its path and name`() = runTest {
        val file = PickedFile("content://picker/memo", "Voice memo.m4a", "audio/mp4", 400L)
        val locator = FakeLocator(mapOf(file.uri to Located.AtPath("/storage/emulated/0/Recordings/Voice memo.m4a")))

        val item = PickedFiles(locator).add(listOf(file), "share").single() as Added.Item

        assertEquals("Voice memo", item.playable.item.title)
        assertEquals("/storage/emulated/0/Recordings/Voice memo.m4a", item.path)
        assertNull("a recording has no artist, and the folder is not one", item.playable.item.author)
        assertTrue(item.playable.item.id.isOnThisPhone)
    }

    @Test
    fun `a generic mime type is judged by the file name`() = runTest {
        val file = PickedFile("content://picker/x", "talk.mp3", "application/octet-stream", null)
        val locator = FakeLocator(mapOf(file.uri to Located.AtPath("/storage/emulated/0/Download/talk.mp3")))

        val result = PickedFiles(locator).add(listOf(file), "share").single()

        assertEquals(PhoneMediaKind.AUDIO, PhoneMediaIds.parse((result as Added.Item).playable.item.id.value)?.first)
    }

    @Test
    fun `a photo or a document is refused, and never looked up`() = runTest {
        val locator = FakeLocator()
        val photo = PickedFile("content://picker/p", "holiday.jpg", "image/jpeg", 10L)
        val doc = PickedFile("content://picker/d", "notes.pdf", "application/pdf", 10L)
        val unknown = PickedFile("content://picker/u", "readme", null, null)

        val result = PickedFiles(locator).add(listOf(photo, doc, unknown), "picker")

        assertEquals(List(3) { PickRefusal.NOT_AUDIO_OR_VIDEO }, result.map { (it as Added.Refused).why })
        assertTrue(locator.located.isEmpty())
    }

    @Test
    fun `a file Totum cannot reach on this phone is refused with where it came from, not copied`() = runTest {
        val locator = FakeLocator(mapOf("content://picker/song" to Located.Nowhere("a cloud provider's file")))

        val refused = PickedFiles(locator).add(listOf(song()), "picker").single() as Added.Refused

        assertEquals(PickRefusal.NO_FILE_TOTUM_CAN_REACH, refused.why)
        assertEquals("a cloud provider's file", refused.detail)
    }

    @Test
    fun `a path Totum is not allowed to read is refused and says so`() = runTest {
        val path = "/storage/emulated/0/Music/ants.m4a"
        val locator = FakeLocator(mapOf("content://picker/song" to inLibrary()), unreadable = setOf(path))

        val refused = PickedFiles(locator).add(listOf(song()), "picker").single() as Added.Refused

        assertEquals(PickRefusal.NOT_ALLOWED_TO_READ, refused.why)
        assertTrue(refused.detail, path in refused.detail)
    }

    @Test
    fun `a library row with no file path is refused rather than guessed`() = runTest {
        val noPath = Located.InMediaStore(row().copy(data = null), "content://media/external/audio/media/7")
        val locator = FakeLocator(mapOf("content://picker/song" to noPath))

        val refused = PickedFiles(locator).add(listOf(song()), "picker").single() as Added.Refused

        assertEquals(PickRefusal.NO_FILE_TOTUM_CAN_REACH, refused.why)
    }

    @Test
    fun `the same file twice in one pick is added once`() = runTest {
        val locator = FakeLocator(
            mapOf("content://picker/a" to inLibrary(), "content://picker/b" to inLibrary()),
        )

        val result = PickedFiles(locator).add(listOf(song("content://picker/a"), song("content://picker/b")), "picker")

        assertEquals(1, result.size)
    }

    @Test
    fun `a mixed pick keeps its order and says each outcome`() = runTest {
        val locator = FakeLocator(
            mapOf(
                "content://picker/one" to inLibrary(),
                "content://picker/two" to Located.AtPath("/storage/emulated/0/Music/two.mp3"),
            ),
        )
        val photo = PickedFile("content://picker/photo", "a.png", "image/png", 1L)

        val result = PickedFiles(locator).add(
            listOf(
                song("content://picker/one"),
                photo,
                PickedFile("content://picker/two", "two.mp3", "audio/mpeg", 5L)
            ),
            "picker",
        )

        assertEquals(listOf("Five Hungry Ants.m4a", "a.png", "two.mp3"), result.map { it.name })
        assertEquals(listOf(true, false, true), result.map { it is Added.Item })
    }

    @Test
    fun `access is asked for every file that is looked up, and failing to keep it stops nothing`() = runTest {
        val locator = FakeLocator(mapOf("content://picker/song" to inLibrary()), grantsKept = false)

        val result = PickedFiles(locator).add(listOf(song()), "share").single()

        assertTrue("access that cannot be kept must not stop the file playing", result is Added.Item)
        assertEquals(listOf("content://picker/song"), locator.kept)
    }

    @Test
    fun `the log says what was picked, how, where it resolved to, and whether access was kept`() = runTest {
        Breadcrumbs.clear()
        val locator = FakeLocator(mapOf("content://picker/song" to inLibrary()), grantsKept = false)

        PickedFiles(locator).add(listOf(song()), via = "open-with")

        val lines = Breadcrumbs.snapshot().filter { it.tag == "phone-media" }.map { it.message }
        assertTrue(
            lines.toString(),
            lines.any { "via=open-with" in it && "kind=AUDIO" in it && "access_kept=false" in it }
        )
        assertTrue(lines.toString(), lines.any { "picked files via open-with: 1 given, 1 added, 0 refused" in it })
        assertNull(lines.firstOrNull { "content://picker/song" in it })
    }

    @Test
    fun `a refusal names the reason in the log without the whole address`() = runTest {
        Breadcrumbs.clear()
        val locator = FakeLocator(
            mapOf("content://com.cloud.files/doc/12" to Located.Nowhere("not a media-store file"))
        )

        PickedFiles(locator).add(listOf(song("content://com.cloud.files/doc/12")), via = "picker")

        val line = Breadcrumbs.snapshot().first { "refused" in it.message && it.tag == "phone-media" }.message
        assertTrue(line, "NO_FILE_TOTUM_CAN_REACH" in line)
        assertTrue(line, "uri_authority=com.cloud.files" in line)
        assertFalse(line, "doc/12" in line)
    }

    @Test
    fun `a media library item address gives its id`() {
        assertEquals(42L, MediaLibraryAddress.idOf("media", listOf("external", "audio", "media", "42")))
        assertEquals(42L, MediaLibraryAddress.idOf("media", listOf("external_primary", "video", "media", "42")))
        assertEquals(7L, MediaLibraryAddress.idOf("media", listOf("external", "file", "7")))
    }

    @Test
    fun `an address that only looks like one gives no id`() {
        assertNull(
            "the photo picker's number is not a library id",
            MediaLibraryAddress.idOf(
                "media",
                listOf("picker", "0", "com.android.providers.media.photopicker", "media", "42")
            )
        )
        assertNull(MediaLibraryAddress.idOf("media", listOf("external", "images", "media", "42")))
        assertNull(MediaLibraryAddress.idOf("com.other.files", listOf("external", "audio", "media", "42")))
        assertNull(MediaLibraryAddress.idOf("media", listOf("external", "audio", "media", "not-a-number")))
        assertNull(MediaLibraryAddress.idOf("media", listOf("audio", "42")))
    }

    @Test
    fun `external storage document ids become real paths`() {
        assertEquals("/storage/emulated/0/Music/a.mp3", ExternalStorageDocs.pathOf("primary:Music/a.mp3"))
        assertEquals("/storage/1234-ABCD/Podcasts/x.m4a", ExternalStorageDocs.pathOf("1234-ABCD:Podcasts/x.m4a"))
        assertEquals(
            "/storage/emulated/0/Download/a.mp3",
            ExternalStorageDocs.pathOf("raw:/storage/emulated/0/Download/a.mp3")
        )
    }

    @Test
    fun `a document id that is not a file path gives none`() {
        assertNull(ExternalStorageDocs.pathOf("msf:1234"))
        assertNull(ExternalStorageDocs.pathOf("primary:"))
        assertNull(ExternalStorageDocs.pathOf("primary:../../data/x.mp3"))
        assertNull(ExternalStorageDocs.pathOf("raw:/data/user/0/x.mp3"))
        assertNull(ExternalStorageDocs.pathOf("raw:/storage/emulated/0/../0/x.mp3"))
        assertNull(ExternalStorageDocs.pathOf(""))
    }
}
