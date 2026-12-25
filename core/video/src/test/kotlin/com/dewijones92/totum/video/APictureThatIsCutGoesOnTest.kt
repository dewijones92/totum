package com.dewijones92.totum.video

import com.dewijones92.totum.common.HttpUrl
import com.dewijones92.totum.data.download.DownloadStrategy
import com.dewijones92.totum.domain.DownloadFailureCause
import com.dewijones92.totum.domain.DownloadState
import com.dewijones92.totum.domain.MediaItem
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.PlayHandle
import com.dewijones92.totum.domain.PlayableItem
import com.dewijones92.totum.domain.SourceId
import com.dewijones92.totum.domain.cause
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.runTest
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.asResponseBody
import okio.Buffer
import okio.ForwardingSource
import okio.buffer
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.net.SocketException

private const val MIB = 1024 * 1024

private class ALineThatCuts : Interceptor {
    val files = mutableMapOf<String, ByteArray>()
    val asked = mutableListOf<String>()
    var bytesUntilCut = Long.MAX_VALUE
    var pictureRefused = false
    var rangesIgnored = false

    override fun intercept(chain: Interceptor.Chain): Response {
        val path = chain.request().url.encodedPath
        val bytes = files.getValue(path)
        val (from, to) = chain.request().header("Range")!!.removePrefix("bytes=").split('-').map(String::toInt)
        asked += "$path $from"
        val answer = Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).message("")
        if (pictureRefused && path == "/video") return answer.code(403).body(Buffer().asResponseBody()).build()
        if (rangesIgnored) return answer.code(200).body(cutting(bytes)).build()
        return answer.code(206).header("Content-Range", "bytes $from-$to/${bytes.size}")
            .body(cutting(bytes.copyOfRange(from, to + 1))).build()
    }

    private fun cutting(bytes: ByteArray) = object : ForwardingSource(Buffer().write(bytes)) {
        override fun read(sink: Buffer, byteCount: Long): Long {
            if (bytesUntilCut == 0L) throw SocketException("Connection reset")
            return super.read(sink, minOf(byteCount, bytesUntilCut)).also { if (it > 0) bytesUntilCut -= it }
        }
    }.buffer().asResponseBody(null, bytes.size.toLong())
}

class APictureThatIsCutGoesOnTest {

    @get:Rule val temp = TemporaryFolder()

    private val sound = ByteArray(1000) { it.toByte() }
    private val picture = ByteArray(6 * MIB) { (it * 7).toByte() }
    private val line = ALineThatCuts().apply {
        files["/audio"] = sound
        files["/video"] = picture
    }
    private var statesItsLength = true

    private val item = PlayableItem(
        MediaItem(MediaItemId("C6pdB9oikdo"), SourceId("yt"), "Illuminati", publishedAt = null, duration = null),
        PlayHandle.Video(HttpUrl.of("https://www.youtube.com/watch?v=C6pdB9oikdo")),
    )

    private val target by lazy { File(temp.root, "C6pdB9oikdo.media") }
    private val folder by lazy { File(temp.root, "C6pdB9oikdo.parts") }

    private fun address(path: String, itag: Int): HttpUrl {
        val length = if (statesItsLength) "&clen=${line.files.getValue(path).size}" else ""
        return HttpUrl.of("https://rr1.example$path?expire=${line.asked.size}&itag=$itag$length")
    }

    private val nothingElse = object : DownloadStrategy {
        override fun download(item: PlayableItem, target: File, audioOnly: Boolean): Flow<DownloadState> =
            flowOf(DownloadState.Failed("must not be asked"))
    }

    private suspend fun tryOnce(bytesUntilCut: Int = Int.MAX_VALUE): DownloadState {
        line.asked.clear()
        line.bytesUntilCut = bytesUntilCut.toLong()
        return PlayerBackedDownloadStrategy(
            resolveAudioUrl = { address("/audio", 251) },
            http = nothingElse,
            resolveVideo = { _, _ ->
                VideoQuality("1080", "1080p", 1080, address("/video", 137), address("/audio", 251))
            },
            fetch = RangedFetch(OkHttpClient.Builder().addInterceptor(line).build(), chunkBytes = 2L * MIB),
            merge = { video, audio, out -> null.also { out.writeBytes(video.readBytes() + audio.readBytes()) } },
        ).download(item, target, audioOnly = false).toList().last()
    }

    private fun assertStoppedByTheNetwork(state: DownloadState) =
        assertEquals("$state", DownloadFailureCause.NETWORK, (state as DownloadState.Failed).cause)

    @Test
    fun `a picture cut on the way goes on from the byte it had, and its sound is not fetched again`() = runTest {
        assertStoppedByTheNetwork(tryOnce(bytesUntilCut = 1000 + 3 * MIB + 5))
        assertEquals(listOf("/audio 0", "/video 0", "/video ${2 * MIB}"), line.asked)

        val done = tryOnce() as DownloadState.Downloaded

        assertEquals("/video ${3 * MIB + 5}", line.asked.first())
        assertTrue("${line.asked}", line.asked.none { it.startsWith("/audio") })
        assertFalse(done.audioOnly)
        assertArrayEquals(picture + sound, target.readBytes())
        assertFalse("nothing is left behind", folder.exists())
    }

    @Test
    fun `after four tries in a row that bring under a mebibyte each, the sound is given and the picture stays`() =
        runTest {
            assertStoppedByTheNetwork(tryOnce(bytesUntilCut = 1000 + 2 * MIB))
            repeat(3) { assertStoppedByTheNetwork(tryOnce(bytesUntilCut = 100 * 1024)) }

            val given = tryOnce(bytesUntilCut = 100 * 1024) as DownloadState.Downloaded

            assertTrue(given.audioOnly)
            assertEquals(39, given.pictureStoppedAt)
            assertArrayEquals(sound, target.readBytes())

            val whole = tryOnce() as DownloadState.Downloaded

            assertEquals("/video ${2 * MIB + 400 * 1024}", line.asked.first())
            assertFalse(whole.audioOnly)
            assertEquals(null, whole.pictureStoppedAt)
            assertArrayEquals(picture + sound, target.readBytes())
        }

    @Test
    fun `a line that cuts often but brings a mebibyte each time never loses the picture`() = runTest {
        repeat(5) { assertStoppedByTheNetwork(tryOnce(bytesUntilCut = MIB)) }

        assertFalse((tryOnce() as DownloadState.Downloaded).audioOnly)
        assertArrayEquals(picture + sound, target.readBytes())
    }

    @Test
    fun `a picture that became another file is fetched from the start once, and after that only its sound`() = runTest {
        assertStoppedByTheNetwork(tryOnce(bytesUntilCut = 1000 + 2 * MIB))
        line.files["/video"] = picture + 1
        assertStoppedByTheNetwork(tryOnce(bytesUntilCut = 2 * MIB + 5))
        assertEquals(listOf("/video 0", "/video ${2 * MIB}"), line.asked)

        line.files["/video"] = picture + 1 + 2
        val given = tryOnce() as DownloadState.Downloaded

        assertTrue(given.audioOnly)
        assertArrayEquals(sound, target.readBytes())
        assertEquals("nothing is asked for a third time", emptyList<String>(), line.asked)
    }

    @Test
    fun `a picture whose address states no length is tried once, and then its sound is given`() = runTest {
        statesItsLength = false

        val given = tryOnce(bytesUntilCut = 1000 + 2 * MIB) as DownloadState.Downloaded

        assertTrue(given.audioOnly)
        assertArrayEquals(sound, target.readBytes())
        assertFalse(folder.exists())
    }

    @Test
    fun `with no length stated and even the sound cut, the picture is not fetched again and again`() =
        runTest {
            statesItsLength = false

            assertStoppedByTheNetwork(tryOnce(bytesUntilCut = 500))
            assertTrue(line.asked.none { it.startsWith("/video") })
            assertStoppedByTheNetwork(tryOnce(bytesUntilCut = 500))
            assertTrue("${line.asked}", line.asked.none { it.startsWith("/video") })

            val given = tryOnce() as DownloadState.Downloaded

            assertTrue(given.audioOnly)
            assertTrue("${line.asked}", line.asked.none { it.startsWith("/video") })
            assertFalse(folder.exists())
        }

    @Test
    fun `a refused picture gives the sound at once, from the bytes that are here`() = runTest {
        line.pictureRefused = true

        val given = tryOnce() as DownloadState.Downloaded

        assertTrue(given.audioOnly)
        assertEquals(null, given.pictureStoppedAt)
        assertArrayEquals(sound, target.readBytes())
        assertEquals(listOf("/audio 0", "/video 0"), line.asked)
        assertFalse(folder.exists())
    }

    @Test
    fun `a server that ignores where to go on from never adds a whole file to a part of one`() = runTest {
        assertStoppedByTheNetwork(tryOnce(bytesUntilCut = 1000 + 2 * MIB))
        line.rangesIgnored = true

        val given = tryOnce() as DownloadState.Downloaded

        assertTrue(given.audioOnly)
        assertArrayEquals(sound, target.readBytes())
    }
}
