package com.dewijones92.totum.data.update

import com.dewijones92.totum.common.HttpUrl
import com.dewijones92.totum.data.download.HttpDownloadStrategy
import com.dewijones92.totum.data.download.partialDownload
import com.dewijones92.totum.domain.DownloadFailureCause
import com.dewijones92.totum.domain.DownloadState
import com.dewijones92.totum.domain.cause
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import mockwebserver3.Dispatcher
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest
import mockwebserver3.SocketEffect
import okhttp3.OkHttpClient
import okio.Buffer
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.MessageDigest
import java.util.concurrent.CopyOnWriteArrayList
import java.util.zip.CRC32
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.random.Random

/** Real zip files with an APK's signature between the files and their list, over a real socket. */
class SmallerUpdateTest {

    @get:Rule
    val temp = TemporaryFolder()

    private val sound = file(1, 700_000)
    private val picture = file(2, 500_000)
    private val code = file(3, 300_000)
    private val installedBytes = apk("sound" to sound, "code" to code, "picture" to picture)
    private val newBytes = apk(
        "sound" to sound,
        "code" to file(4, 310_000),
        "picture" to picture,
        "extra" to file(5, 20_000),
    )
    private val installed by lazy { temp.newFile("base.apk").apply { writeBytes(installedBytes) } }
    private val target by lazy { File(temp.root, "totum-0.1.8.apk") }

    private var served = newBytes
    private var browser: ByteArray? = null
    private var isGone = false
    private var sendsParts = true
    private var breaksAt: Int? = null
    private var silent = false
    private var down = false
    private var busyAt: Int? = null
    private val ranges = CopyOnWriteArrayList<IntRange>()
    private var wholeAsked = 0
    private val server = MockWebServer().apply {
        dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse =
                answer(request.headers["Range"], browser.takeIf { "browser" in request.target } ?: served)
        }
        start()
    }

    private fun answer(range: String?, served: ByteArray): MockResponse {
        if (down || (silent && range != null)) {
            return MockResponse.Builder().onResponseStart(SocketEffect.CloseSocket()).build()
        }
        if (isGone) return MockResponse.Builder().code(404).build()
        if (range == null || !sendsParts) {
            wholeAsked++
            return MockResponse.Builder().body(Buffer().write(served)).build()
        }
        val (from, to) = range.removePrefix("bytes=").split('-')
        val first = from.toInt()
        val last = to.toIntOrNull() ?: served.lastIndex
        if (busyAt?.let { it in first..last } == true) return MockResponse.Builder().code(503).build()
        ranges += first..last
        val body = MockResponse.Builder().code(206)
            .addHeader("Content-Range", "bytes $first-$last/${served.size}")
            .body(Buffer().write(served, first, last - first + 1))
        if (breaksAt?.let { it in first..last } == true) body.onResponseBody(SocketEffect.CloseSocket())
        return body.build()
    }

    private val client = OkHttpClient()
    private val smaller by lazy { SmallerUpdate(client, { installed }, HttpDownloadStrategy(client)) }

    private fun release(sha256: String? = sha(newBytes), size: Long? = newBytes.size.toLong()) = Release(
        AppVersion.parse("0.1.8")!!,
        "v0.1.8",
        HttpUrl.of("https://example.org/v0.1.8"),
        null,
        ReleaseApk(HttpUrl.of(server.url("/totum.apk").toString()), size, sha256),
    )

    private fun fetch(release: Release = release()): List<DownloadState> =
        runBlocking { smaller.download(release, release.apkDownload()!!, target).toList() }

    private val asked: Int get() = ranges.sumOf { it.count() }

    @After
    fun stop() {
        server.close()
    }

    @Test
    fun `only what is new is fetched, and the file is the released one byte for byte`() {
        val size = runBlocking { smaller.sizeOf(release()) }!!
        val steps = fetch()

        assertArrayEquals(newBytes, target.readBytes())
        assertEquals(DownloadState.Downloaded(target.absolutePath), steps.last())
        assertEquals("the whole file was never asked for", 0, wholeAsked)
        assertTrue("$size", size.toFetch in 330_000..340_000 && size.whole == newBytes.size.toLong())
        assertTrue("asked for $asked bytes of ${newBytes.size}", asked < size.toFetch + 140_000)
        val last = steps.filterIsInstance<DownloadState.Downloading>().last()
        assertEquals("the bar ends with what had to be fetched", size.toFetch to size.toFetch, last.bytes())
        assertArrayEquals("the installed app is only read", installedBytes, installed.readBytes())
    }

    @Test
    fun `a server that sends no parts gives the whole file, as before`() {
        sendsParts = false

        val steps = fetch()

        assertEquals(DownloadState.Downloaded(target.absolutePath), steps.last())
        assertArrayEquals(newBytes, target.readBytes())
        assertNull("nothing smaller is promised on the screen", runBlocking { smaller.sizeOf(release()) })
    }

    @Test
    fun `a connection that breaks keeps what is there, and the next attempt asks only for the rest`() {
        runBlocking { smaller.sizeOf(release()) }
        ranges.clear()
        breaksAt = newBytes.size - 1

        val broken = fetch().last() as DownloadState.Failed
        val kept = target.inPieces().length()
        breaksAt = null
        silent = true
        assertTrue("one attempt that brings nothing keeps it", fetch().last() is DownloadState.Failed)
        assertEquals(kept, target.inPieces().length())
        silent = false
        ranges.clear()
        fetch()

        assertEquals(DownloadFailureCause.NETWORK, broken.cause)
        assertTrue("kept $kept", kept > 1_400_000)
        assertTrue("then asked for $ranges", ranges.size == 1 && ranges.single().first >= kept)
        assertArrayEquals(newBytes, target.readBytes())
        assertFalse(target.inPieces().exists())
        assertEquals(0, wholeAsked)
    }

    @Test
    fun `when nothing more comes twice in a row the whole file is asked for`() {
        runBlocking { smaller.sizeOf(release()) }
        breaksAt = newBytes.size - 1
        fetch()
        silent = true

        assertTrue(fetch().last() is DownloadState.Failed)
        assertEquals(0, wholeAsked)
        fetch()

        assertEquals(1, wholeAsked)
        assertArrayEquals(newBytes, target.readBytes())
        assertFalse("the pieces are of no use any more", target.inPieces().exists())
    }

    @Test
    fun `a server that is busy for a moment turns nothing off, and the next attempt asks only for the rest`() {
        busyAt = newBytes.lastIndex
        assertNull(runBlocking { smaller.sizeOf(release()) })
        busyAt = null
        assertNotNull("the banner can say it a moment later", runBlocking { smaller.sizeOf(release()) })

        busyAt = newBytes.lastIndex
        val busy = fetch().last() as DownloadState.Failed
        val kept = target.inPieces().length()
        busyAt = null
        ranges.clear()
        fetch()

        assertEquals("HTTP 503" to DownloadFailureCause.NETWORK, busy.reason to busy.cause)
        assertTrue("kept $kept", kept > 1_400_000)
        assertTrue("then asked for $ranges", ranges.size == 1 && ranges.single().first >= kept)
        assertArrayEquals(newBytes, target.readBytes())
        assertEquals(0, wholeAsked)
    }

    @Test
    fun `a first request that breaks does not fetch the whole file`() {
        silent = true
        assertTrue(fetch().single() is DownloadState.Failed)
        silent = false
        fetch()

        assertEquals(0, wholeAsked)
        assertArrayEquals(newBytes, target.readBytes())
    }

    @Test
    fun `a first request that breaks counts for its release alone, and not after a time without a connection`() {
        silent = true
        fetch()
        val next = release().copy(version = AppVersion.parse("0.1.9")!!)
        assertTrue(fetch(next).single() is DownloadState.Failed)
        assertEquals("one attempt at each", 0, wholeAsked)

        down = true
        repeat(3) { fetch(next) }
        down = false
        assertTrue(fetch(next).single() is DownloadState.Failed)
        assertEquals("the connection is back, and one request broke", 0, wholeAsked)
    }

    @Test
    fun `without any connection the pieces stay, however often it is tried`() {
        runBlocking { smaller.sizeOf(release()) }
        breaksAt = newBytes.lastIndex
        fetch()
        val kept = target.inPieces().length()
        down = true
        repeat(4) { assertTrue(fetch().last() is DownloadState.Failed) }
        assertEquals(kept, target.inPieces().length())

        down = false
        breaksAt = null
        ranges.clear()
        fetch()

        assertEquals(1, ranges.size)
        assertEquals(0, wholeAsked)
        assertArrayEquals(newBytes, target.readBytes())
    }

    @Test
    fun `a part of the whole file and the pieces are never both on the disk`() {
        runBlocking { smaller.sizeOf(release()) }
        target.partialDownload().writeBytes(newBytes.copyOf(300_000))
        breaksAt = newBytes.lastIndex
        fetch()

        assertTrue(target.inPieces().exists())
        assertFalse(target.partialDownload().exists())
        val (fetched, toFetch) = fetchedOf(target.inPieces().noteBeside().readText(), target.inPieces().length())!!
        assertTrue("$fetched of $toFetch", fetched in 310_000L until toFetch && toFetch < 340_000)

        breaksAt = null
        fetch()
        assertFalse(target.inPieces().noteBeside().exists())
    }

    @Test
    fun `put together but not the released file, it is thrown away and fetched whole`() {
        val steps = fetch(release(sha256 = sha(installedBytes)))

        assertTrue("it did come in pieces first", ranges.size > 1)
        val again = runBlocking { smaller.sizeOf(release(sha256 = sha(installedBytes))) }
        assertNull("and they are not fetched again", again)
        assertEquals(1, wholeAsked)
        assertEquals(DownloadState.Downloaded(target.absolutePath), steps.last())
        assertArrayEquals(newBytes, target.readBytes())
        assertFalse(target.inPieces().exists())
    }

    @Test
    fun `without a checksum or a size nothing is put together`() {
        for (unknown in listOf(release(sha256 = null), release(size = null))) {
            target.delete()
            fetch(unknown)
            assertArrayEquals(newBytes, target.readBytes())
        }
        assertEquals(2, wholeAsked)
        assertTrue("$ranges", ranges.isEmpty())
    }

    @Test
    fun `an app that has next to nothing in common, or cannot be read, is fetched whole`() {
        installed.writeBytes(apk("sound" to file(8, 700_000), "code" to code))
        fetch()
        assertEquals(1, wholeAsked)

        target.delete()
        installed.writeBytes(ByteArray(5_000))
        SmallerUpdate(client, { installed }, HttpDownloadStrategy(client)).let { fresh ->
            runBlocking { fresh.download(release(), release().apkDownload()!!, target).toList() }
        }
        assertEquals(2, wholeAsked)
        assertArrayEquals(newBytes, target.readBytes())
    }

    @Test
    fun `an update that would take very many requests is fetched whole`() {
        val same = (0 until 50).map { "same$it" to file(100 + it, 70_000) }
        val old = same.flatMapIndexed { i, one -> listOf(one, "other$i" to file(200 + i, 100)) }
        val new = same.flatMapIndexed { i, one -> listOf(one, "other$i" to file(300 + i, 100)) }
        installed.writeBytes(apk(*old.toTypedArray()))
        served = apk(*new.toTypedArray())

        fetch(release(sha(served), served.size.toLong()))

        assertEquals(1, wholeAsked)
        assertArrayEquals(served, target.readBytes())
    }

    @Test
    fun `a whole file that is nearly here is finished instead`() {
        target.partialDownload().writeBytes(newBytes.copyOf(newBytes.size - 1_000))

        fetch()

        assertEquals(newBytes.size - 1_000..newBytes.lastIndex, ranges.last())
        assertArrayEquals(newBytes, target.readBytes())
    }

    @Test
    fun `files that moved in the APK, or are packed, are taken too`() {
        val words = ByteArray(400_000) { "tide lamp oar "[Random(it / 7).nextInt(14)].code.toByte() }
        installed.writeBytes(apk("words" to words, "sound" to sound, "code" to code, packed = setOf("words")))
        served = apk("code" to file(6, 90_000), "sound" to sound, "words" to words, packed = setOf("words"), pad = 9)
        val release = release(sha(served), served.size.toLong())

        val size = runBlocking { smaller.sizeOf(release) }!!
        fetch(release)

        assertTrue("$size", size.toFetch < 100_000)
        assertArrayEquals(served, target.readBytes())
        assertEquals(0, wholeAsked)
    }

    @Test
    fun `two apps, one after the other, each come from their own installed file and lie in their own place`() {
        val engine = file(7, 900_000)
        val installedBrowser = apk("engine" to engine, "code" to file(8, 60_000))
        val newBrowser = apk("engine" to engine, "code" to file(9, 70_000)).also { browser = it }
        val base = temp.newFile("browser-base.apk").apply { writeBytes(installedBrowser) }
        val totum = release()
        val app = checkNotNull(ReleasedApp.browserFor(listOf("arm64-v8a")))
        val apk = ReleaseApk(
            HttpUrl.of(server.url("/${app.apkName}").toString()),
            newBrowser.size.toLong(),
            sha(newBrowser),
        )
        val next = totum.copy(tag = ReleasedApp.BROWSER_TAG, apk = apk, app = app)
        val places = listOf(totum, next).map { release ->
            val folder = temp.newFolder(release.app.key)
            UpdateFiles({ folder }, release.app) { _, _ -> ApkVerdict.Genuine }
        }
        val fetches = listOf(smaller, SmallerUpdate(client, { base }, HttpDownloadStrategy(client)))

        listOf(totum, next).forEachIndexed { at, release ->
            val place = places[at]
            place.keepOnly(listOf(release))
            place.remember(release)
            runBlocking { fetches[at].download(release, release.apkDownload()!!, place.apkOf(release)).toList() }
        }

        assertArrayEquals(newBytes, places[0].apkOf(totum).readBytes())
        assertArrayEquals(newBrowser, places[1].apkOf(next).readBytes())
        assertEquals("each comes in parts", 0, wholeAsked)
        assertEquals(listOf(totum), places[0].held().map { it.release })
        assertEquals(listOf(next), places[1].held().map { it.release })
        assertArrayEquals("the installed browser is only read", installedBrowser, base.readBytes())
        assertNull(
            "with Totum's own file as the base next to nothing would be alike",
            runBlocking { SmallerUpdate(client, { installed }, HttpDownloadStrategy(client)).sizeOf(next) },
        )
    }

    @Test
    fun `an app that is not installed comes whole, and no part is asked for first`() {
        val first = SmallerUpdate(client, { throw IOException("not installed") }, HttpDownloadStrategy(client))

        assertNull(runBlocking { first.sizeOf(release()) })
        runBlocking { first.download(release(), release().apkDownload()!!, target).toList() }

        assertArrayEquals(newBytes, target.readBytes())
        assertEquals(1, wholeAsked)
        assertEquals(emptyList<IntRange>(), ranges.toList())
    }

    @Test
    fun `a file that is gone says so, before the first part and after it`() {
        isGone = true
        assertTrue(saysTheFileIsGone((fetch().last() as DownloadState.Failed).reason))

        isGone = false
        val later = SmallerUpdate(client, { installed }, HttpDownloadStrategy(client))
        assertNotNull(runBlocking { later.sizeOf(release()) })
        isGone = true
        val end = runBlocking { later.download(release(), release().apkDownload()!!, target).toList() }.last()
        assertTrue("$end", saysTheFileIsGone((end as DownloadState.Failed).reason))
        assertFalse(target.exists())
    }

    @Test
    fun `a file that was replaced in the meantime comes whole, so that its version can be read`() {
        assertNotNull(runBlocking { smaller.sizeOf(release()) })
        val newer = apk("sound" to sound, "code" to file(10, 330_000), "picture" to picture)
        served = newer

        assertEquals(DownloadState.Downloaded(target.absolutePath), fetch().last())
        assertArrayEquals(newer, target.readBytes())
        assertEquals(1, wholeAsked)
    }

    private fun DownloadState.Downloading.bytes() = downloadedBytes to totalBytes

    private fun file(seed: Int, bytes: Int) = Random(seed).nextBytes(bytes)

    private fun sha(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }

    /** [pad] bytes more in the header of each file that is not packed: an aligned APK has them. */
    private fun apk(vararg files: Pair<String, ByteArray>, packed: Set<String> = emptySet(), pad: Int = 0): ByteArray {
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { zip ->
            for ((name, bytes) in files) {
                val isPacked = name in packed
                zip.putNextEntry(if (isPacked) ZipEntry(name).apply { time = MADE_AT } else stored(name, bytes, pad))
                zip.write(bytes)
                zip.closeEntry()
            }
        }
        return signed(out.toByteArray())
    }

    private fun stored(name: String, bytes: ByteArray, pad: Int) = ZipEntry(name).apply {
        time = MADE_AT
        method = ZipEntry.STORED
        size = bytes.size.toLong()
        crc = CRC32().apply { update(bytes) }.value
        if (pad > 0) extra = byteArrayOf(122, 122, (pad - 4).toByte()) + ByteArray(pad - 3)
    }

    private fun signed(zip: ByteArray): ByteArray {
        val end = zip.size - 22
        val listFrom = ByteBuffer.wrap(zip).order(ByteOrder.LITTLE_ENDIAN).getInt(end + 16)
        val inner = file(listFrom, 3_000)
        val length = inner.size + 24L
        val block = ByteBuffer.allocate(inner.size + 32).order(ByteOrder.LITTLE_ENDIAN)
            .putLong(length).put(inner).putLong(length).put("APK Sig Block 42".toByteArray())
        val moved = zip.copyOfRange(listFrom, zip.size)
        ByteBuffer.wrap(moved).order(ByteOrder.LITTLE_ENDIAN).putInt(moved.size - 6, listFrom + block.capacity())
        return zip.copyOf(listFrom) + block.array() + moved
    }

    private companion object {
        const val MADE_AT = 1_000_000_000_000
    }
}
