package com.dewijones92.totum.cli.serve

import com.dewijones92.totum.cli.testsupport.OwnedScope
import com.dewijones92.totum.common.BotBackOff
import com.dewijones92.totum.common.PoliteGate
import com.dewijones92.totum.data.ask.AskAnswer
import com.dewijones92.totum.data.ask.AskRequest
import com.dewijones92.totum.data.ask.VetAnswer
import com.dewijones92.totum.data.ask.VetRequest
import com.dewijones92.totum.data.backup.BackupItem
import com.dewijones92.totum.data.home.HomeAnswer
import com.dewijones92.totum.data.home.HomeJobState
import com.dewijones92.totum.data.home.HomeJobsClient
import com.dewijones92.totum.data.home.HomeUploadFrame
import com.dewijones92.totum.polite.Politeness
import kotlinx.coroutines.runBlocking
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayInputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

class AFileSentFromThePhoneIsStoredOnThePiTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private val scope = OwnedScope()
    private val polite = Politeness(PoliteGate(maxInFlight = 4, perSecond = 1_000.0, burst = 1_000), BotBackOff())
    private val noInternet = Interceptor { throw IOException("this test fetches nothing: ${it.request().url}") }
    private val noBrain = object : Brain {
        override suspend fun suggest(request: AskRequest) = AskAnswer(emptyList())
        override suspend fun vet(request: VetRequest) = VetAnswer(emptyList())
    }
    private val downloads by lazy { tmp.newFolder("downloads") }
    private val home by lazy { piWith(freeFloorBytes = 0) }
    private val server = lazy { AskServer(noBrain, scope, HomeRoutes(home)).start(0) }
    private val base by lazy { "http://localhost:${server.value.address.port}" }
    private val phone by lazy { HomeJobsClient(OkHttpClient(), base, { "a-device-token" }) }

    private val episode = BackupItem(
        "https://feed.example/ep/1/?a=b c",
        "feed",
        "🎙️ An episode",
        contentKind = "STANDARD",
        playbackType = "PODCAST",
    )
    private val sound = ByteArray(200_000) { (it % 251).toByte() }
    private val video = ByteArray(300_000) { (it % 241).toByte() }

    private fun piWith(freeFloorBytes: Long) = HomeDownloads(
        dataDir = tmp.newFolder("data"),
        downloadDir = downloads,
        scope = scope,
        freeFloorBytes = freeFloorBytes,
        polite = polite,
        transport = noInternet,
    )

    @After
    fun stop() {
        if (server.isInitialized()) server.value.stop(0)
        scope.shutDown()
    }

    private fun send(bytes: ByteArray, audioOnly: Boolean, onSent: (Long, Long) -> Unit = { _, _ -> }) = runBlocking {
        val file = tmp.newFile().apply { writeBytes(bytes) }
        phone.upload(episode, audioOnly, file, onSent)
    }

    private fun storedBytes(): ByteArray? = runBlocking { home.fileOf(episode.itemId)?.readBytes() }

    private fun halfFiles() = downloads.listFiles().orEmpty().filter { it.name.endsWith(".part") }.map(File::getName)

    private fun put(query: String, body: HttpRequest.BodyPublisher): HttpResponse<String> =
        HttpClient.newHttpClient().send(
            HttpRequest.newBuilder(URI("$base/files?$query")).PUT(body).build(),
            HttpResponse.BodyHandlers.ofString(),
        )

    @Test
    fun `the file arrives whole, is listed as a finished job, and can be read back`() {
        val progress = mutableListOf<Pair<Long, Long>>()

        assertEquals(HomeAnswer.Ok(Unit), send(video, audioOnly = false) { sent, total -> progress += sent to total })

        assertArrayEquals(video, storedBytes())
        val job = runBlocking { home.jobs().jobs.single() }
        assertEquals(HomeJobState.DONE, job.state)
        assertEquals("🎙️ An episode", job.item.title)
        assertEquals(false, job.audioOnly)
        assertEquals("the progress ends at the whole", progress.last().second, progress.last().first)
        assertEquals("it only ever grows", progress.map { it.first }.sorted(), progress.map { it.first })
        assertEquals(emptyList<String>(), halfFiles())
    }

    @Test
    fun `a sound-only file never replaces the full copy, and the phone is told why`() {
        send(video, audioOnly = false)

        val answer = send(sound, audioOnly = true)

        assertEquals(HomeAnswer.No("❌ The Pi already has the full copy", httpCode = 409), answer)
        assertArrayEquals(video, storedBytes())
        assertEquals(emptyList<String>(), halfFiles())
    }

    @Test
    fun `the full copy replaces a sound-only one, as one job`() {
        send(sound, audioOnly = true)

        assertEquals(HomeAnswer.Ok(Unit), send(video, audioOnly = false))

        assertArrayEquals(video, storedBytes())
        val job = runBlocking { home.jobs().jobs.single() }
        assertEquals(false, job.audioOnly)
    }

    @Test
    fun `an upload that does not say how long it is, names another item, or carries no item is refused`() {
        val framed = HomeUploadFrame.header(episode) + ByteArray(2_000)
        val unsized = HttpRequest.BodyPublishers.ofInputStream { ByteArrayInputStream(framed) }

        assertEquals(411, put("id=x", unsized).statusCode())
        assertEquals(400, put("id=another", HttpRequest.BodyPublishers.ofByteArray(framed)).statusCode())
        assertEquals(400, put("id=x", HttpRequest.BodyPublishers.ofString("no item line")).statusCode())

        assertTrue(runBlocking { home.jobs().jobs }.isEmpty())
        assertEquals(emptyList<String>(), halfFiles())
    }

    @Test
    fun `a file bigger than the room left is refused before any of it is written`() {
        val full = piWith(freeFloorBytes = Long.MAX_VALUE)
        val framed = HomeUploadFrame.header(episode) + sound

        val answer = runBlocking {
            full.receive(episode.itemId, audioOnly = true, framed.size.toLong(), ByteArrayInputStream(framed))
        }

        assertEquals(413, (answer as Received.Refused).code)
        assertTrue(answer.why, "Too big for the Pi" in answer.why)
        assertEquals(emptyList<String>(), halfFiles())
    }

    @Test
    fun `an upload that ends early is refused, registers nothing and leaves nothing behind`() {
        val framed = HomeUploadFrame.header(episode) + sound
        val cutShort = ByteArrayInputStream(framed.copyOf(framed.size - 1_000))

        val answer = runBlocking {
            home.receive(episode.itemId, audioOnly = true, framed.size.toLong(), cutShort)
        }

        assertEquals(400, (answer as Received.Refused).code)
        assertTrue(runBlocking { home.jobs().jobs }.isEmpty())
        assertEquals(emptyList<String>(), halfFiles())
    }

    @Test
    fun `a connection that breaks mid-upload leaves no half file filling the Pi's disk`() {
        val framed = HomeUploadFrame.header(episode) + sound

        assertThrows(IOException::class.java) {
            runBlocking {
                val body = ActsAfter(framed, HALF_WAY) { throw IOException("connection reset") }
                home.receive(episode.itemId, audioOnly = true, framed.size.toLong(), body)
            }
        }

        assertEquals(emptyList<String>(), halfFiles())
        assertTrue(runBlocking { home.jobs().jobs }.isEmpty())
    }

    @Test
    fun `a broken sending that ends during its own resend does not take the resend's file with it`() {
        send(sound, audioOnly = true)
        val framed = HomeUploadFrame.header(episode) + video
        val firstIsHalfWay = CountDownLatch(1)
        val firstMayBreak = CountDownLatch(1)
        val firstHasEnded = CountDownLatch(1)
        val first = thread {
            val body = ActsAfter(framed, HALF_WAY) {
                firstIsHalfWay.countDown()
                firstMayBreak.awaitOrFail()
                throw IOException("connection reset")
            }
            runCatching { runBlocking { receiveVideo(framed, body) } }
            firstHasEnded.countDown()
        }
        firstIsHalfWay.awaitOrFail()

        val resend = ActsAfter(framed, HALF_WAY) {
            firstMayBreak.countDown()
            firstHasEnded.awaitOrFail()
        }
        val answer = runBlocking { receiveVideo(framed, resend) }
        first.join()

        assertEquals(Received.Stored(video.size.toLong()), answer)
        assertArrayEquals(video, storedBytes())
        assertEquals(emptyList<String>(), halfFiles())
    }

    private suspend fun receiveVideo(framed: ByteArray, body: InputStream) =
        home.receive(episode.itemId, audioOnly = false, framed.size.toLong(), body)

    private fun CountDownLatch.awaitOrFail() =
        check(await(WAIT_S, TimeUnit.SECONDS)) { "the other sending never got there" }

    /** Hands over [bytes], and does [act] once when [left] of them have been read. */
    private class ActsAfter(bytes: ByteArray, private var left: Int, private val act: () -> Unit) : InputStream() {
        private val inner = ByteArrayInputStream(bytes)
        private var acted = false

        override fun read(): Int {
            actIfDue()
            return inner.read().also { left-- }
        }

        override fun read(into: ByteArray, off: Int, len: Int): Int {
            actIfDue()
            return inner.read(into, off, if (acted) len else minOf(len, left)).also { left -= it }
        }

        private fun actIfDue() {
            if (acted || left > 0) return
            acted = true
            act()
        }
    }

    private companion object {
        const val HALF_WAY = 150_000
        const val WAIT_S = 30L
    }
}
