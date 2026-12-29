package com.dewijones92.totum.playback.cast

import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.SurfaceTexture
import android.media.Image
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.util.Log
import android.view.Surface
import androidx.media3.common.util.UnstableApi
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.domain.CastScreen
import com.dewijones92.totum.domain.VideoCodecFamily
import com.dewijones92.totum.playback.VolumeBoost
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.net.HttpURLConnection
import java.net.ServerSocket
import java.net.URL
import java.nio.ByteBuffer
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.concurrent.thread
import kotlin.math.abs
import kotlin.math.roundToInt

/** With Android's own codecs in software. The films are from tools/ci/make-odd-films.sh. */
@UnstableApi
@RunWith(AndroidJUnit4::class)
class ThePhoneConvertsAPictureTest {

    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext
    private val port = ServerSocket(0).use { it.localPort }
    private val here = "http://127.0.0.1:$port"
    private val files = mutableListOf<File>()
    private val sent = File(context.cacheDir, "sent.mp4")
    private val server = CastStreamServer(
        engines = { MediaCodecAudioEngine(context, it.source, it.label, { VolumeBoost.OFF }, cutter = null) },
        skipSilence = { false },
        host = object : CastHostPort {
            override val vpnInTheWay = false
            override fun baseUrl(port: Int) = here
            override fun hold(active: Boolean) = Unit
        },
        tvs = CastStatus { }.apply {
            connected(CastTv("Plain TV", CastScreen("Plain TV", setOf(VideoCodecFamily.AVC), 1080, known = true)))
        },
        tools = null,
        port = port,
        // An emulator is sometimes slower than the film, and here only what comes out counts.
        now = { 0L },
        pictures = PhonePictureEngines(context),
    )

    @Before
    fun listen() {
        Diag.sink = Diag.Sink { _, tag, message, error -> Log.i("totum-$tag", message, error) }
    }

    @After
    fun tidy() {
        server.stopAll()
        files.forEach { it.delete() }
    }

    @Test(timeout = 120_000)
    fun anHevcFilmArrivesAsH264WithEveryColourInItsOwnSecond() = assertTheFilm(converted("odd-hevc.mp4"), 320 to 180)

    @Test(timeout = 120_000)
    fun anOldAviArrivesToo() = assertTheFilm(converted("odd-mpeg4.avi"), 320 to 180)

    /** Android has no decoder for it on most phones. Of its 150 pictures it writes down the time of 19. */
    @Test(timeout = 120_000)
    fun aFilmFromADvdArrives() {
        val seen = converted("odd-mpeg2.mpg")

        assertTheFilm(seen, 320 to 180)
        assertTrue("$seen", seen.zipWithNext().all { (a, b) -> b.atMs - a.atMs in 39..41 })
    }

    /** The same film on a disc for 60 Hz: 24 pictures a second, and every other one stays up half as long again. */
    @Test(timeout = 120_000)
    fun aFilmDvdForSixtyHertzKeepsItsPace() {
        val seen = converted("odd-three-two.mpg").map { it.atMs }
        val meant = seen.indices.map { (it * 2 + (it + 1) / 2) * 1_001L / 60 }

        assertTrue("$seen", seen.size > 140 && seen.zip(meant).all { (at, wanted) -> abs(at - wanted) <= 2 })
    }

    @Test(timeout = 120_000)
    fun aPictureTakenInTwoHalvesHasNoCombs() {
        val seen = converted("odd-halves.mpg")

        assertTheFilm(seen, 352 to 288)
        assertTrue("${seen.map { it.comb }}", seen.all { it.comb < 40 })
    }

    @Test(timeout = 120_000)
    fun aFilmInTenBitsArrives() = assertTheFilm(converted("odd-h264-10bit.mp4"), 320 to 180)

    @Test(timeout = 120_000)
    fun aFilmShotUprightArrivesUpright() = assertTheFilm(converted("odd-lying.mp4"), 180 to 320)

    @Test(timeout = 120_000)
    fun aGreyOfAnHdrFilmIsAsBrightAsItWasMeant() {
        val greys = converted("odd-hdr10.webm").map { it.middle }

        assertTrue("$greys", greys.isNotEmpty() && greys.all { grey -> grey.all { it in 160..210 } })
    }

    @Test(timeout = 120_000)
    fun aJumpBeginsWithThePictureOfThatPlace() {
        val seen = converted("odd-hevc.mp4", pieces = listOf(1))

        assertTrue("$seen", seen.take(20).all { it.isA("cyan") } && seen.takeLast(20).all { it.isA("magenta") })
        assertTrue("begins at ${placeOf(sent)}ms", placeOf(sent) in 3_990..4_040)
    }

    @Test(timeout = 120_000)
    fun aPhotoBecomesAFilmThatStandsStill() {
        val photo = File(context.cacheDir, "odd-photo.jpg").also { files += it }
        val cyan = Bitmap.createBitmap(640, 360, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.CYAN) }
        photo.outputStream().use { cyan.compress(Bitmap.CompressFormat.JPEG, 95, it) }

        val seen = framesSent(Stills.itemOf(photo), pieces = listOf(0, 1))

        assertEquals(640 to 360, seen.first().size)
        assertEquals((0L..7L).map { it * 1_000 }, seen.map { it.atMs })
        assertTrue("$seen", seen.all { it.isA("cyan") })
    }

    @Test
    fun theDotsOfADvdAreNotSquare() {
        val dvd = MediaFormat.createVideoFormat("video/mpeg2", 720, 576).apply {
            setInteger(MediaFormat.KEY_PIXEL_ASPECT_RATIO_WIDTH, 64)
            setInteger(MediaFormat.KEY_PIXEL_ASPECT_RATIO_HEIGHT, 45)
        }

        assertEquals("video/mpeg2 1024x576", "${MediaCodecPictureEngine.probeOf(dvd, 0)}")
    }

    /** The film lasts six seconds and its sound an hour. */
    @Test(timeout = 120_000)
    fun aPictureThatStandsForAnHourIsNotMadeAtOnce() {
        val film = kept("odd-hevc.mp4")
        val sink = FirstPieces(untilUs = 12_000_000)
        val plan = ConvertPlan(ConvertedShape(320, 180, 180, 30, 500), "film", 0, 3_600_000_000)
        val converter = thread { MediaCodecPictureEngine(context, film.path, "film").convert(plan, sink) }

        while (sink.nextKeyUs <= 12_000_000) Thread.sleep(20)
        Thread.sleep(2_000)
        val last = sink.madeUs.last()
        sink.isOver = true
        converter.join()
        assertTrue("it went on to ${last / 1_000}ms", last < 20_000_000)
    }

    /** Red for two seconds, then nothing until the tenth, a second of blue, and more than a minute of sound alone. */
    @Test(timeout = 120_000)
    fun aJumpToWhereNoPictureBeginsShowsTheOneThatIsUp() {
        val film = CastItem("film", kept("odd-stands.mp4").path)

        val late = framesSent(film, pieces = listOf(15))
        assertTrue("$late", late.size == 4 && late.all { it.isA("blue") })

        // The piece before it makes the converter begin anew at the next one that is asked for.
        val inTheHole = framesSent(film, pieces = listOf(1), first = listOf(15))
        assertTrue("$inTheHole", inTheHole.size == 4 && inTheHole.all { it.isA("red") })
    }

    /** As where a picture stands still: ten seconds go in, and nothing that came out has been counted yet. */
    @Test(timeout = 60_000)
    fun everyPieceBeginsWithAKeyFrameThoughNothingIsKnownToBeOut() {
        val sink = KnowsOfNothing()
        val encoder = PictureEncoder(ConvertedShape(320, 180, 180, 30, 500), sink)
        try {
            PictureCanvas(encoder.input, 320, 180).use { canvas ->
                canvas.takeIn(Bitmap.createBitmap(320, 180, Bitmap.Config.ARGB_8888))
                (0L..9L).forEach { second ->
                    encoder.before(second * 1_000_000)
                    canvas.sendOut(second * 1_000_000, black = false)
                    encoder.given()
                }
                encoder.end()
                while (!encoder.isDone) if (encoder.drain() == 0) Thread.sleep(2)
            }
        } finally {
            encoder.close()
        }

        assertEquals(listOf(0L, 4_000_000L, 8_000_000L), sink.keysUs)
    }

    @Test
    fun anEncoderSaysThatItDoesNotTakeAShape() {
        val shape = ConvertedShape(100_000, 100_000, 1080, 30, 6_000)

        assertThrows(ShapeRefused::class.java) { PictureEncoder(shape, FirstPieces(0)) }
    }

    @Test
    fun aDecoderThatBrokeDownMakesWayForAnother() {
        val decoders = PictureDecoders()
        val film = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_HEVC, 320, 180)
        val paper = Surface(SurfaceTexture(false))
        fun next() = decoders.started(film, paper, "a film").run { name.also { close() } }

        val first = next()
        assertTrue(decoders.brokeDown(first))

        assertNotEquals(first, next())
        assertFalse("it is not tried for ever", decoders.brokeDown(first))
    }

    /** [comb] is the most that a line differs from the next one, below the white band. */
    private class Seen(
        val atMs: Long,
        val size: Pair<Int, Int>,
        val middle: List<Int>,
        val top: List<Int>,
        val comb: Int,
    ) {
        fun isA(colour: String): Boolean = middle.zip(checkNotNull(COLOURS[colour])).all { (is8, wanted) ->
            if (wanted == 0) is8 < 90 else is8 > 160
        }

        override fun toString() = "${atMs}ms middle=$middle top=$top"
    }

    private class KnowsOfNothing : ConvertSink {
        val keysUs = mutableListOf<Long>()

        override val nextKeyUs = 0L
        override fun stale() = false
        override fun waitWhileAhead() = Unit
        override fun parameters(bytes: ByteArray) = Unit
        override fun picture(atUs: Long, key: Boolean, bytes: ByteArray) {
            if (key) keysUs += atUs
        }
    }

    /** Lets the converter make what lies before [untilUs], and then keeps it waiting. */
    private class FirstPieces(private val untilUs: Long) : ConvertSink {
        val madeUs = CopyOnWriteArrayList<Long>()

        @Volatile override var nextKeyUs = 0L

        @Volatile var isOver = false

        override fun stale() = isOver
        override fun parameters(bytes: ByteArray) = Unit
        override fun waitWhileAhead() {
            while (nextKeyUs > untilUs && !isOver) Thread.sleep(20)
        }

        override fun picture(atUs: Long, key: Boolean, bytes: ByteArray) {
            madeUs += atUs
            if (key && atUs >= nextKeyUs) nextKeyUs = (atUs / PIECE_US + 1) * PIECE_US
        }
    }

    private fun assertTheFilm(seen: List<Seen>, size: Pair<Int, Int>) {
        assertEquals(size, seen.first().size)
        assertTrue("begins at ${seen.first().atMs}ms", seen.first().atMs <= 100)
        assertTrue("ends at ${seen.last().atMs}ms", seen.last().atMs in 5_900..6_200)
        val steps = seen.zipWithNext { a, b -> b.atMs - a.atMs }
        assertTrue("$steps", steps.all { it in 20..100 })
        COLOURS.keys.forEachIndexed { second, colour ->
            val then = seen.filter { it.atMs in second * 1_000L + 120..second * 1_000L + 880 }
            assertTrue("$colour in second $second: $then", then.size > 10 && then.all { it.isA(colour) })
        }
        assertTrue("the band is on top: ${seen.first()}", seen.all { frame -> frame.top.all { it > 190 } })
    }

    private fun converted(asset: String, pieces: List<Int> = listOf(0, 1)): List<Seen> =
        framesSent(CastItem("film", kept(asset).path), pieces)

    private fun kept(asset: String): File = File(context.cacheDir, asset).also { file ->
        files += file
        instrumentation.context.assets.open(asset).use { from -> file.outputStream().use(from::copyTo) }
    }

    private fun framesSent(item: CastItem, pieces: List<Int>, first: List<Int> = emptyList()): List<Seen> {
        val url = checkNotNull(server.urlFor(item))
        val base = url.substringBeforeLast('/')
        val manifest = String(get(url))
        assertTrue(manifest, "avc1." in manifest)
        first.forEach { get("$base/video/$it.m4s") }
        files += sent
        sent.writeBytes(get("$base/video/init.mp4"))
        pieces.forEach { sent.appendBytes(get("$base/video/$it.m4s")) }
        return framesOf(sent)
    }

    /** What the first piece says of its place. Android's reader counts from the first piece of a file instead. */
    private fun placeOf(film: File): Long {
        val bytes = film.readBytes()
        val name = "tfdt".toByteArray()
        val at = (0..bytes.size - name.size).first { from -> name.indices.all { bytes[from + it] == name[it] } }
        val said = ByteBuffer.wrap(bytes, at + name.size, 1 + 3 + Long.SIZE_BYTES)
        return if (said.int ushr 24 == 1) said.long else said.int.toLong()
    }

    private fun get(url: String): ByteArray = (URL(url).openConnection() as HttpURLConnection).run {
        assertEquals(url, 200, responseCode)
        inputStream.use { it.readBytes() }
    }

    private fun framesOf(film: File): List<Seen> {
        val extractor = MediaExtractor().apply { setDataSource(film.path) }
        extractor.selectTrack(0)
        val format = extractor.getTrackFormat(0)
        assertEquals(MediaFormat.MIMETYPE_VIDEO_AVC, format.getString(MediaFormat.KEY_MIME))
        val codec = MediaCodec.createDecoderByType(MediaFormat.MIMETYPE_VIDEO_AVC)
        codec.configure(format, null, null, 0)
        codec.start()
        val seen = mutableListOf<Seen>()
        val info = MediaCodec.BufferInfo()
        var fed = false
        while (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM == 0) {
            if (!fed) fed = feed(codec, extractor)
            val at = codec.dequeueOutputBuffer(info, WAIT_US)
            if (at < 0) continue
            if (info.size > 0) seen += checkNotNull(codec.getOutputImage(at)).use { it.seenAt(info.presentationTimeUs) }
            codec.releaseOutputBuffer(at, false)
        }
        codec.release()
        extractor.release()
        return seen
    }

    private fun feed(codec: MediaCodec, extractor: MediaExtractor): Boolean {
        val at = codec.dequeueInputBuffer(WAIT_US)
        if (at < 0) return false
        val bytes = extractor.readSampleData(checkNotNull(codec.getInputBuffer(at)), 0)
        if (bytes < 0) {
            codec.queueInputBuffer(at, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
            return true
        }
        codec.queueInputBuffer(at, 0, bytes, extractor.sampleTime, 0)
        extractor.advance()
        return false
    }

    private fun Image.seenAt(us: Long): Seen {
        val across = cropRect.width()
        val down = cropRect.height()
        val lines = (40 until down - 8).map { row -> colourAt(across / 2, row)[1] }
        val comb = lines.zipWithNext { a, b -> abs(a - b) }.max()
        return Seen(us / 1_000, across to down, colourAt(across / 2, down / 2), colourAt(across / 2, 8), comb)
    }

    /** Red, green and blue, from the way every HD film is written down (BT.709, 16 to 235). */
    private fun Image.colourAt(x: Int, y: Int): List<Int> {
        fun of(plane: Int, column: Int, row: Int) = planes[plane].run {
            (buffer.get(row * rowStride + column * pixelStride).toInt() and 0xFF).toDouble()
        }
        val light = (of(0, x, y) - 16) * 1.164
        val u = of(1, x / 2, y / 2) - 128
        val v = of(2, x / 2, y / 2) - 128
        return listOf(light + 1.793 * v, light - 0.213 * u - 0.533 * v, light + 2.112 * u)
            .map { it.roundToInt().coerceIn(0, 255) }
    }

    private companion object {
        const val WAIT_US = 10_000L
        const val PIECE_US = 4_000_000L
        val COLOURS = mapOf(
            "red" to listOf(1, 0, 0),
            "green" to listOf(0, 1, 0),
            "blue" to listOf(0, 0, 1),
            "yellow" to listOf(1, 1, 0),
            "cyan" to listOf(0, 1, 1),
            "magenta" to listOf(1, 0, 1),
        )
    }
}
