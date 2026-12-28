package com.dewijones92.totum.playback.cast

import com.dewijones92.totum.common.testing.TestPorts
import com.dewijones92.totum.domain.AUDIO_EXTENSIONS
import com.dewijones92.totum.domain.VIDEO_EXTENSIONS
import com.dewijones92.totum.playback.cast.control.TakesFile
import com.dewijones92.totum.playback.cast.control.TakesFiles
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.nio.file.Files
import java.util.concurrent.atomic.AtomicLong

class SharedMediaTest {

    private val port = TestPorts.free()
    private val host = FakeCastHost("http://phone:$port")
    private val dir = Files.createTempDirectory("shared-media").toFile()
    private val clock = AtomicLong(1_000_000L)
    private val ticks = mutableListOf<Pair<Long, () -> Unit>>()
    private val server = CastStreamServer(
        engines = { FakeAudioEngine() },
        skipSilence = { false },
        host = host,
        tvs = FakeCastTv(),
        tools = null,
        port = port,
        later = { delay, run -> ticks += delay to run },
        now = clock::get,
        sharesFrom = listOf(dir),
    )

    @After
    fun tidy() {
        server.stopAll()
    }

    private fun media(name: String, size: Int = 200): File =
        File(dir, name).apply { writeBytes(ByteArray(size) { (it % 251).toByte() }) }

    private class Fetched(val status: Int, val type: String?, val body: ByteArray, val contentRange: String?)

    private fun fetch(url: String, range: String? = null): Fetched {
        val local = url.replace("http://phone:$port", "http://127.0.0.1:$port")
        val connection = URL(local).openConnection() as HttpURLConnection
        range?.let { connection.setRequestProperty("Range", it) }
        val status = connection.responseCode
        val stream = if (status >= HTTP_ERROR) connection.errorStream else connection.inputStream
        return Fetched(
            status,
            connection.contentType,
            stream?.use { it.readBytes() } ?: ByteArray(0),
            connection.getHeaderField("Content-Range"),
        )
    }

    @Test
    fun `a video on the phone is served at a keyed address that keeps its file type in the name`() {
        val file = media("Holiday 2026.MP4")

        val url = server.shareMedia(file)!!

        assertTrue(url, Regex("""http://phone:$port/p/[0-9a-f]{16}/media\.mp4""").matches(url))
        assertFalse("the key belongs in the path, never a query", url.contains('?'))
        val got = fetch(url)
        assertEquals(200, got.status)
        assertEquals("video/mp4", got.type)
        assertEquals(file.readBytes().toList(), got.body.toList())
    }

    @Test
    fun `a song is served as audio and a range answers exactly those bytes`() {
        val file = media("track.m4a")

        val got = fetch(server.shareMedia(file)!!, range = "bytes=10-19")

        assertEquals(206, got.status)
        assertEquals("audio/mp4", got.type)
        assertEquals("bytes 10-19/200", got.contentRange)
        assertEquals(file.readBytes().copyOfRange(10, 20).toList(), got.body.toList())
    }

    @Test
    fun `an address this phone makes is known for one, and no other is`() {
        assertTrue(SharedAddress.isOne(server.shareMedia(media("track.MP3"))!!))
        assertTrue(SharedAddress.isOne(server.sharePicture(media("beach.jpg"))!!))
        listOf(
            "http://phone:1/p/0123456789abcdef/media.mp4?a=1",
            "http://phone:1/p/0123456789abcdef/../media.mp4",
            "http://phone:1/p/short/media.mp4",
            "http://phone:1/x/p/0123456789abcdef/media.mp4",
            "http://a@phone:1/p/0123456789abcdef/media.mp4",
            "http://phone:1/files?/p/0123456789abcdef/media.mp4",
        ).forEach { assertFalse(it, SharedAddress.isOne(it)) }
    }

    @Test
    fun `only a file of a known media type is shared`() {
        assertNull(server.shareMedia(media("recording")))
        assertNull(server.shareMedia(media("notes.txt")))
        assertNull(server.shareMedia(media("index.json")))
    }

    @Test
    fun `every kind of file the app calls sound or video has a type to be shared as`() {
        (VIDEO_EXTENSIONS + AUDIO_EXTENSIONS).forEach { extension ->
            assertNotNull(extension, SharedFiles.typeOf(File("item.$extension"), Sharing.MEDIA))
        }
        assertEquals("video/mp2t", fetch(server.shareMedia(media("recording.ts"))!!).type)
        assertEquals("audio/mp4", fetch(server.shareMedia(media("book.m4b"))!!).type)
    }

    @Test
    fun `the less common sound and video endings a phone lists have a type too`() {
        val sound = listOf("mp1", "mp2", "mpa", "m4r", "f4a", "adts", "ac3", "a52", "ec3", "eac3", "spx", "amr", "wma")
        val video = listOf("mp4v", "f4v", "m2v", "m2t", "mpe", "3gp2", "3gpp2", "qt", "asf", "mpg", "wmv")

        assertEquals(emptyList<String>(), sound.filterNot { typeOfEnding(it).startsWith("audio/") })
        assertEquals(emptyList<String>(), video.filterNot { typeOfEnding(it).startsWith("video/") })
        assertEquals("audio/mpeg", fetch(server.shareMedia(media("song.mp2"))!!).type)
    }

    private fun typeOfEnding(extension: String): String =
        SharedFiles.typeOf(File("item.$extension"), Sharing.MEDIA).orEmpty()

    @Test
    fun `sharing the same file twice gives the same address and keeps one entry`() {
        val file = media("again.mp3")

        val first = server.shareMedia(file)!!
        val second = server.shareMedia(file)!!

        assertEquals(first, second)
    }

    @Test
    fun `a missing file or no address means nothing is shared`() {
        assertNull(server.shareMedia(File(dir, "gone.mp4")))
        host.base = null
        assertNull(server.shareMedia(media("x.mp4")))
    }

    @Test
    fun `a link nobody was given, or one that left the path, answers not found`() {
        server.shareMedia(media("a.mp4"))

        assertEquals(404, fetch("http://phone:$port/p/ffffffffffffffff/media.mp4").status)
        assertEquals(404, fetch("http://phone:$port/p/../../etc/passwd").status)
    }

    @Test
    fun `a link stops working six hours after it was last used and not before`() {
        val url = server.shareMedia(media("long.mp4"))!!

        clock.addAndGet(SharedFiles.LINK_LIFETIME_MS - 1)
        assertEquals(200, fetch(url).status)
        clock.addAndGet(SharedFiles.LINK_LIFETIME_MS - 1)
        assertEquals("using it renewed it", 200, fetch(url).status)
        clock.addAndGet(SharedFiles.LINK_LIFETIME_MS + 1)
        assertEquals(404, fetch(url).status)
    }

    @Test
    fun `no more than five hundred and twelve media links are kept, the least recently used going first`() {
        val urls = (1..513).map { server.shareMedia(media("m$it.mp3", size = 8))!! }

        assertEquals(404, fetch(urls.first()).status)
        assertEquals(200, fetch(urls.last()).status)
        assertEquals(200, fetch(urls[1]).status)
    }

    @Test
    fun `media links and picture links are limited separately`() {
        val pictureUrls = (1..16).map { server.sharePicture(media("p$it.jpg", size = 8))!! }
        (1..20).forEach { server.shareMedia(media("s$it.mp3", size = 8)) }

        assertEquals(200, fetch(pictureUrls.first()).status)
    }

    @Test
    fun `the phone is held awake while a shared file is fetched and let go once nobody asks for ten minutes`() {
        val url = server.shareMedia(media("film.mp4"))!!
        assertEquals(listOf(true), host.holds)

        fetch(url)
        assertEquals("a fetch while held takes no second lock", listOf(true), host.holds)

        clock.addAndGet(CastStreamServer.FILES_QUIET_MS - 1)
        ticks.removeLast().second()
        assertEquals(listOf(true), host.holds)

        clock.addAndGet(2)
        ticks.removeLast().second()
        assertEquals(listOf(true, false), host.holds)
    }

    @Test
    fun `the phone stays awake for a TV that plays an original, also when no shared file is asked for`() {
        val bytes = checkNotNull(javaClass.getResourceAsStream("/cast/song.mp3")).use { it.readBytes() }
        val song = File(dir, "song.mp3").apply { writeBytes(bytes) }

        isHeldUntilLetGo("song") {
            val original = server.originalFor(CastItem("song", song.path), "TV", TakesFiles { TakesFile.As(it.type) })
            assertTrue(original is Original.Given)
        }
    }

    @Test
    fun `the phone stays awake for a TV that plays a list it passes on, also when no shared file is asked for`() {
        val list = "https://manifest.googlevideo.com/api/manifest/hls_playlist/id/made-up/file/index.m3u8"

        isHeldUntilLetGo("video") { assertNotNull(server.urlFor(CastItem("video", list))) }
    }

    private fun isHeldUntilLetGo(mediaId: String, send: () -> Unit) {
        val shared = server.shareMedia(media("film.mp4"))!!
        send()
        sharedFilesGoQuiet()
        assertTrue("held", host.holds.last())
        assertFalse("let go while a TV still fetches", false in host.holds)

        server.release(mediaId)
        assertEquals(200, fetch(shared).status)
        assertTrue("held for the shared file", host.holds.last())
        sharedFilesGoQuiet()
        assertFalse("nothing is sent any more", host.holds.last())
    }

    private fun sharedFilesGoQuiet() {
        clock.addAndGet(CastStreamServer.FILES_QUIET_MS + 1)
        ticks.removeLast().second()
    }

    @Test
    fun `a fetch after the locks were let go takes them again`() {
        val url = server.shareMedia(media("film.mp4"))!!
        clock.addAndGet(CastStreamServer.FILES_QUIET_MS + 1)
        ticks.removeLast().second()
        assertEquals(listOf(true, false), host.holds)

        assertEquals(200, fetch(url).status)

        assertEquals(listOf(true, false, true), host.holds)
        assertNotNull(ticks.lastOrNull())
    }

    private companion object {
        const val HTTP_ERROR = 400
    }
}
