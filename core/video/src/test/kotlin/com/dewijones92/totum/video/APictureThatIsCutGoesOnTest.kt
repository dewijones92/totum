package com.dewijones92.totum.video

import com.dewijones92.totum.common.HttpUrl
import com.dewijones92.totum.data.download.DownloadStrategy
import com.dewijones92.totum.data.download.FallbackDownloadStrategy
import com.dewijones92.totum.domain.DownloadFailureCause
import com.dewijones92.totum.domain.DownloadState
import com.dewijones92.totum.domain.MediaItem
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.PlayHandle
import com.dewijones92.totum.domain.PlayableItem
import com.dewijones92.totum.domain.SourceId
import com.dewijones92.totum.domain.StoppedAt
import com.dewijones92.totum.domain.cause
import com.dewijones92.totum.domain.deservesAnotherRoute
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
import java.io.IOException
import java.net.SocketException

private const val MIB = 1024 * 1024

private class ALineThatCuts : Interceptor {
    val files = mutableMapOf<String, ByteArray>()
    val asked = mutableListOf<String>()
    var bytesUntilCut = Long.MAX_VALUE
    var pictureRefused = false
    var leasesThatRanOut = 0
    var bytesPerLease = Int.MAX_VALUE
    var tooManyAsked = false
    var rangesIgnored = false
    var answersFromTheStart = false

    override fun intercept(chain: Interceptor.Chain): Response {
        val path = chain.request().url.encodedPath
        val bytes = files.getValue(path)
        val (from, to) = chain.request().header("Range")!!.removePrefix("bytes=").split('-').map(String::toInt)
        asked += "$path $from"
        val answer = Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).message("")
        if (pictureRefused && path == "/video") return answer.code(403).body(Buffer().asResponseBody()).build()
        val lease = chain.request().url.queryParameter("lease")!!.toInt()
        val ranOut = lease < leasesThatRanOut || from / bytesPerLease > lease
        if (ranOut) return answer.code(403).body(Buffer().asResponseBody()).build()
        if (tooManyAsked) return answer.code(429).body(Buffer().asResponseBody()).build()
        if (rangesIgnored) return answer.code(200).body(cutting(bytes)).build()
        val begins = if (answersFromTheStart) 0 else from
        return answer.code(206).header("Content-Range", "bytes $begins-$to/${bytes.size}")
            .body(cutting(bytes.copyOfRange(begins, to + 1))).build()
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
    private var lookupsFail = false
    private var lookupsFailAfterARefusal = false
    private var chunkBytes = 2L * MIB
    private var lease = 0
    private var itag = 137

    private val item = PlayableItem(
        MediaItem(MediaItemId("C6pdB9oikdo"), SourceId("yt"), "Illuminati", publishedAt = null, duration = null),
        PlayHandle.Video(HttpUrl.of("https://www.youtube.com/watch?v=C6pdB9oikdo")),
    )

    private val target by lazy { File(temp.root, "C6pdB9oikdo.media") }
    private val folder by lazy { File(temp.root, "C6pdB9oikdo.parts") }

    private fun address(path: String, itag: Int): HttpUrl {
        val length = if (statesItsLength) "&clen=${line.files.getValue(path).size}" else ""
        return HttpUrl.of("https://rr1.example$path?lease=$lease&n=${line.asked.size}&itag=$itag$length")
    }

    private val nothingElse = object : DownloadStrategy {
        override fun download(item: PlayableItem, target: File, audioOnly: Boolean): Flow<DownloadState> =
            flowOf(DownloadState.Failed("must not be asked"))
    }

    private suspend fun tryOnce(bytesUntilCut: Int = Int.MAX_VALUE, maxHeight: Int? = null): DownloadState {
        line.asked.clear()
        line.bytesUntilCut = bytesUntilCut.toLong()
        return signedIn().download(item, target, audioOnly = false, maxHeight = maxHeight).toList().last()
    }

    private fun signedIn() =
        PlayerBackedDownloadStrategy(
            resolveAudioUrl = { address("/audio", 251).takeUnless { lookupsFail } },
            http = nothingElse,
            resolveVideo = { _, _ ->
                VideoQuality("1080", "1080p", 1080, address("/video", itag), address("/audio", 251))
                    .takeUnless { lookupsFail }
            },
            fetch = inRanges(),
            merge = { video, audio, out -> null.also { out.writeBytes(video.readBytes() + audio.readBytes()) } },
            forgetAddress = {
                lease++
                lookupsFail = lookupsFail || lookupsFailAfterARefusal
            },
        )

    private fun inRanges() =
        RangedFetch(OkHttpClient.Builder().addInterceptor(line).build(), chunkBytes = chunkBytes)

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
            assertEquals(StoppedAt(39), given.pictureStoppedAt)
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
    fun `sizes chosen by hand one after the other are no file that changed, so the picture is still had`() = runTest {
        itag = 136
        assertStoppedByTheNetwork(tryOnce(bytesUntilCut = 1000 + 2 * MIB, maxHeight = 720))
        itag = 137
        assertStoppedByTheNetwork(tryOnce(bytesUntilCut = 2 * MIB, maxHeight = 1080))
        itag = 136

        val done = tryOnce(maxHeight = 720) as DownloadState.Downloaded

        assertEquals("/video 0", line.asked.first())
        assertFalse(done.audioOnly)
        assertArrayEquals(picture + sound, target.readBytes())
    }

    @Test
    fun `a size that flips by itself under one ask does not start from zero for ever`() = runTest {
        assertStoppedByTheNetwork(tryOnce(bytesUntilCut = 1000 + 2 * MIB, maxHeight = 1080))
        itag = 136
        assertStoppedByTheNetwork(tryOnce(bytesUntilCut = 2 * MIB, maxHeight = 1080))
        itag = 137

        val given = tryOnce(maxHeight = 1080) as DownloadState.Downloaded

        assertTrue(given.audioOnly)
        assertEquals(emptyList<String>(), line.asked)
    }

    @Test
    fun `an address that ran out halfway is asked for afresh, and the picture goes on in the same try`() = runTest {
        assertStoppedByTheNetwork(tryOnce(bytesUntilCut = 1000 + 3 * MIB))
        line.leasesThatRanOut = 1

        val done = tryOnce() as DownloadState.Downloaded

        assertEquals(listOf("/video ${3 * MIB}", "/video ${3 * MIB}", "/video ${5 * MIB}"), line.asked)
        assertFalse(done.audioOnly)
        assertArrayEquals(picture + sound, target.readBytes())
    }

    @Test
    fun `a picture refused halfway with a fresh address too is not asked for a third time`() = runTest {
        assertStoppedByTheNetwork(tryOnce(bytesUntilCut = 1000 + 3 * MIB))
        line.leasesThatRanOut = Int.MAX_VALUE

        val given = tryOnce() as DownloadState.Downloaded

        assertEquals(listOf("/video ${3 * MIB}", "/video ${3 * MIB}"), line.asked)
        assertEquals(1, lease)
        assertTrue(given.audioOnly)
        assertEquals("the row says why", StoppedAt(50, refused = true), given.pictureStoppedAt)
        assertArrayEquals(sound, target.readBytes())

        line.leasesThatRanOut = 0
        assertFalse("asked for again, it goes on", (tryOnce() as DownloadState.Downloaded).audioOnly)
        assertEquals("/video ${3 * MIB}", line.asked.first())
    }

    @Test
    fun `a phone that changes its network twice in one film keeps the film`() = runTest {
        line.bytesPerLease = 2 * MIB

        val done = tryOnce() as DownloadState.Downloaded

        assertEquals("two refusals, each after more of the picture", 2, lease)
        assertFalse(done.audioOnly)
        assertArrayEquals(picture + sound, target.readBytes())
    }

    @Test
    fun `an address that always refuses after a bit gets five fresh ones, also over a restart of the app`() = runTest {
        chunkBytes = 1L * MIB
        line.files["/video"] = ByteArray(8 * MIB)
        line.bytesPerLease = MIB
        assertStoppedByTheNetwork(tryOnce(bytesUntilCut = 1000 + 3 * MIB + MIB / 2))
        assertEquals(3, lease)

        val given = tryOnce() as DownloadState.Downloaded

        assertEquals("five in all", 5, lease)
        assertEquals(StoppedAt(81, refused = true), given.pictureStoppedAt)
        assertArrayEquals(sound, target.readBytes())
    }

    @Test
    fun `being told to wait is no refusal and uses none of the fresh addresses`() = runTest {
        assertStoppedByTheNetwork(tryOnce(bytesUntilCut = 1000 + 2 * MIB))
        line.tooManyAsked = true

        assertStoppedByTheNetwork(tryOnce())

        assertEquals(0, lease)
        assertFalse(File(folder, "refused").exists())
    }

    @Test
    fun `a network that is gone while the fresh address is looked up costs nothing of the film`() = runTest {
        assertStoppedByTheNetwork(tryOnce(bytesUntilCut = 1000 + 3 * MIB))
        line.leasesThatRanOut = 1
        lookupsFailAfterARefusal = true

        assertStoppedByTheNetwork(tryOnce())
        assertEquals("what is here stays", 3L * MIB, File(folder, "video").length())

        lookupsFail = false
        assertFalse((tryOnce() as DownloadState.Downloaded).audioOnly)
        assertEquals("/video ${3 * MIB}", line.asked.first())
        assertArrayEquals(picture + sound, target.readBytes())
    }

    @Test
    fun `lookups that find nothing while YouTube asks to wait wait as told, and never cost the picture`() = runTest {
        assertStoppedByTheNetwork(tryOnce(bytesUntilCut = 1000 + 3 * MIB))
        lookupsFail = true
        val told = DownloadState.Failed("told to wait", DownloadFailureCause.TOLD_TO_WAIT, askAgainAtMs = 5)
        val ytDlp = object : DownloadStrategy {
            override fun download(item: PlayableItem, target: File, audioOnly: Boolean) = flowOf(told)
        }
        val both = FallbackDownloadStrategy(ytDlp, signedIn()) { it.deservesAnotherRoute }

        repeat(6) {
            val failed = both.download(item, target, audioOnly = false).toList().last() as DownloadState.Failed
            assertEquals(DownloadFailureCause.TOLD_TO_WAIT, failed.cause)
            assertEquals("the time it was told", 5L, failed.askAgainAtMs)
        }

        lookupsFail = false
        assertFalse((tryOnce() as DownloadState.Downloaded).audioOnly)
        assertEquals("/video ${3 * MIB}", line.asked.first())
    }

    @Test
    fun `lookups that find nothing four times give the sound that is here, and the row says why`() = runTest {
        assertStoppedByTheNetwork(tryOnce(bytesUntilCut = 1000 + 3 * MIB))
        lookupsFail = true
        repeat(3) { assertStoppedByTheNetwork(tryOnce()) }

        val given = tryOnce() as DownloadState.Downloaded

        assertEquals(StoppedAt(50, refused = true), given.pictureStoppedAt)
        assertArrayEquals(sound, target.readBytes())
        assertEquals("nothing was fetched for it", emptyList<String>(), line.asked)

        lookupsFail = false
        assertFalse((tryOnce() as DownloadState.Downloaded).audioOnly)
        assertEquals("/video ${3 * MIB}", line.asked.first())
    }

    @Test
    fun `a disk that fills up while the sound is copied never leaves half a sound`() {
        val kept = temp.newFile("audio").apply { writeBytes(sound) }

        kept.copiedOrMovedTo(target) { from, to ->
            to.writeBytes(from.readBytes().copyOf(400))
            throw IOException("write failed: ENOSPC (No space left on device)")
        }

        assertArrayEquals(sound, target.readBytes())
        assertFalse(kept.exists())
    }

    @Test
    fun `a whole video that cannot be put in its place is a try that failed, and says why`() = runTest {
        File(target, "in the way").mkdirs()

        val failed = tryOnce() as DownloadState.Failed

        assertTrue("$failed", failed.reason.startsWith("the signed-in video fetch stopped"))
        assertTrue("what was fetched is still here", File(folder, "merged").exists())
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

    @Test
    fun `a part keeps exactly its own bytes when the server answers with the whole file or from another place`() =
        runTest {
            val begun = picture.copyOf(2 * MIB)
            listOf(true, false).forEach { sendsTheWholeFile ->
                line.rangesIgnored = sendsTheWholeFile
                line.answersFromTheStart = !sendsTheWholeFile
                val part = File(temp.root, "part").apply { writeBytes(begun) }

                val stopped = inRanges().fetch(address("/video", itag), part, goOn = true) {}

                assertArrayEquals("the whole file sent: $sendsTheWholeFile", begun, part.readBytes())
                assertTrue("$stopped", stopped?.reason.orEmpty().startsWith("the server sent"))
            }
        }
}
