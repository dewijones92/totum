package com.dewijones92.totum.playback

import androidx.test.ext.junit.rules.ActivityScenarioRule
import androidx.test.platform.app.InstrumentationRegistry
import com.dewijones92.totum.MainActivity
import com.dewijones92.totum.TotumApplication
import com.dewijones92.totum.common.Breadcrumbs
import com.dewijones92.totum.common.HttpUrl
import com.dewijones92.totum.domain.MediaItem
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.PlayHandle
import com.dewijones92.totum.domain.PlayableItem
import com.dewijones92.totum.domain.SourceId
import com.dewijones92.totum.settings.PlaybackMode
import com.dewijones92.totum.support.LeavesTheAppAsItFound
import com.dewijones92.totum.support.PlaybackWaits
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import java.io.OutputStream
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.concurrent.thread

/** The home server's sound-only playlist for a film, played by the real player, when it stops growing. */
class AFilmsSoundThatRanOutGoesOnFromTheFilmTest {
    @get:Rule(order = LeavesTheAppAsItFound.OUTERMOST)
    val leavesTheAppAsItFound = LeavesTheAppAsItFound()

    @get:Rule
    val activity = ActivityScenarioRule(MainActivity::class.java)

    private val assets = InstrumentationRegistry.getInstrumentation().context.assets
    private val app =
        InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as TotumApplication
    private val container get() = app.container
    private val controller get() = container.playbackController
    private val queue get() = container.playbackQueue

    private val film by lazy { assets.open("clip.mp4").use { it.readBytes() } }
    private val piece by lazy { assets.open("gaps.mp3").use { it.readBytes() } }
    private val asked = CopyOnWriteArrayList<String>()
    private lateinit var socket: ServerSocket

    @Volatile private var lastLine = ""

    @Before
    fun startTheHomeServer() {
        Breadcrumbs.clear()
        socket = ServerSocket(0)
        thread(isDaemon = true, name = "sound-only-test-server") { serveUntilClosed() }
        runBlocking(Dispatchers.Main) {
            withTimeoutOrNull(START_MS) { while (controller.player == null) delay(PlaybackWaits.POLL_MS) }
            assertNotNull("the controller never connected", controller.player)
            controller.setSkipSilence(false)
            queue.clear()
            container.appPreferences.setPlaybackMode(PlaybackMode.AUDIO)
            container.appPreferences.setAutoDownloadQueue(false)
        }
    }

    @After
    fun tearDown() {
        container.appPreferences.setPlaybackMode(PlaybackMode.AUTO)
        container.appPreferences.setAutoDownloadQueue(true)
        runBlocking(Dispatchers.Main) {
            queue.clear()
            controller.player?.stop()
            controller.player?.clearMediaItems()
        }
        runCatching { socket.close() }
    }

    @Test
    fun a_sound_that_ran_out_goes_on_from_the_film_at_the_same_place_once() = runBlocking(Dispatchers.Main) {
        lastLine = "#EXT-X-TOTUM-NO-MORE-ROOM\n"
        queue.playNow(film("ran-out"))
        assertPlaysTheSound("ran-out")

        val onTheFilm = awaitSource("/stream/")
        assertTrue("it never went on from the film. ${whatHappened()}", onTheFilm)
        val state = PlaybackWaits.awaitStateOf(controller, MediaItemId("ran-out"), START_MS) {
            it.isPlaying && it.positionMs >= PIECE_MS - NEAR_MS
        }

        assertNotNull("the film does not play from the listener's place. ${whatHappened()}", state)
        assertTrue("it started too far on: ${state?.positionMs}", state!!.positionMs < PIECE_MS + FAR_MS)
        assertEquals("the picture stays off", false, state.hasVideo)
        val sound = asked.count { "/audio/" in it }
        delay(SETTLE_MS)
        assertEquals("nothing goes back to the sound-only stream", sound, asked.count { "/audio/" in it })
        assertEquals(1, Breadcrumbs.snapshot().count { "the sound-only stream of ran-out ended" in it.message })
    }

    @Test
    fun a_playlist_that_only_stands_still_never_makes_it_go_on_from_the_film() = runBlocking(Dispatchers.Main) {
        lastLine = ""
        queue.playNow(film("slow"))
        assertPlaysTheSound("slow")

        val gaveUp = withTimeoutOrNull(GIVE_UP_MS) {
            while (Breadcrumbs.snapshot().none { "giving up on the stream" in it.message }) delay(PlaybackWaits.POLL_MS)
        }

        assertNotNull("recovery never came to the end of its tries. ${whatHappened()}", gaveUp)
        assertTrue(whatHappened(), Breadcrumbs.snapshot().any { "noMoreRoom=false" in it.message })
        delay(SETTLE_MS)
        val plays = Breadcrumbs.snapshot().map { it.message }.filter { it.startsWith("play slow from") }
        assertTrue("$plays", plays.size > 1)
        assertEquals("it went on from the film", emptyList<String>(), plays.filter { "/stream/" in it })
    }

    private suspend fun assertPlaysTheSound(id: String) {
        val playing = PlaybackWaits.awaitStateOf(controller, MediaItemId(id), START_MS) { it.isPlaying }
        assertNotNull("the sound-only stream never played. ${whatHappened()}", playing)
        assertTrue(source(), "/audio/" in source())
    }

    private fun source() = controller.player?.currentMediaItem?.localConfiguration?.uri?.toString().orEmpty()

    private suspend fun awaitSource(part: String) = withTimeoutOrNull(RUN_OUT_MS) {
        while (part !in source()) delay(PlaybackWaits.POLL_MS)
        true
    } ?: false

    private fun whatHappened() = "source=${source()} asked=${asked.takeLast(TRAIL)} trail=" +
        Breadcrumbs.snapshot().takeLast(TRAIL).map { it.message }

    private fun film(id: String): PlayableItem {
        val base = "http://127.0.0.1:${socket.localPort}"
        return PlayableItem(
            MediaItem(
                id = MediaItemId(id),
                sourceId = SourceId("torrent"),
                title = "a film made for this test",
                publishedAt = null,
                duration = null,
                mediaUrl = HttpUrl.of("$base/stream/film.mp4"),
            ),
            PlayHandle.Podcast(audioUrl = HttpUrl.of("$base/audio/abc/1/index.m3u8")),
        )
    }

    private fun serveUntilClosed() {
        while (!socket.isClosed) {
            val client = runCatching { socket.accept() }.getOrNull() ?: return
            thread(isDaemon = true) { runCatching { client.use(::answer) } }
        }
    }

    private fun answer(client: Socket) {
        val reader = client.getInputStream().bufferedReader()
        val line = reader.readLine() ?: return
        val from = generateSequence { reader.readLine()?.takeIf { it.isNotBlank() } }.toList()
            .firstOrNull { it.startsWith("Range:", ignoreCase = true) }
            ?.substringAfter("bytes=")?.substringBefore('-')?.toIntOrNull()
        asked += line
        val out = client.getOutputStream()
        when {
            "index.m3u8" in line -> out.send("application/vnd.apple.mpegurl", (PLAYLIST + lastLine).toByteArray(), null)
            "/audio/" in line -> out.send("audio/mpeg", piece, from)
            else -> out.send("video/mp4", film, from)
        }
        out.flush()
    }

    private fun OutputStream.send(type: String, whole: ByteArray, from: Int?) {
        val start = (from ?: 0).coerceIn(0, whole.size)
        val status = if (from == null) "200 OK" else "206 Partial Content"
        val range = if (from == null) "" else "Content-Range: bytes $start-${whole.size - 1}/${whole.size}\r\n"
        write(
            (
                "HTTP/1.1 $status\r\nContent-Type: $type\r\nAccept-Ranges: bytes\r\n$range" +
                    "Content-Length: ${whole.size - start}\r\nConnection: close\r\n\r\n"
                ).toByteArray(),
        )
        write(whole, start, whole.size - start)
    }

    private companion object {
        const val PIECE_MS = 24_058L
        const val PLAYLIST = "#EXTM3U\n#EXT-X-VERSION:3\n#EXT-X-TARGETDURATION:2\n#EXT-X-MEDIA-SEQUENCE:0\n" +
            "#EXTINF:24.058,\nindex0.mp3\n"
        const val START_MS = 60_000L
        const val RUN_OUT_MS = 90_000L
        const val GIVE_UP_MS = 180_000L
        const val SETTLE_MS = 5_000L
        const val NEAR_MS = 3_000L
        const val FAR_MS = 15_000L
        const val TRAIL = 25
    }
}
