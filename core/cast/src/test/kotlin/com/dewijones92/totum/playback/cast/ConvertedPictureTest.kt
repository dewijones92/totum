package com.dewijones92.totum.playback.cast

import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.domain.sending.Reason
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import kotlin.concurrent.thread

class ConvertedPictureTest {

    private val clock = WorkClock()
    private var hot = false
    private val pace = ConvertPace({ hot }, clock::now)
    private val opened = CopyOnWriteArrayList<ConvertedPicture>()
    private val fellBehind = CopyOnWriteArrayList<String>()
    private val none = RangeReader { error("a converted picture reads nothing itself") }

    private val before = Diag.sink

    @After
    fun tearDown() {
        opened.forEach { it.close() }
        Diag.sink = before
    }

    private fun picture(engine: PictureEngine, idleMs: Long = 60_000) =
        ConvertedPicture(engine, "film/1", pace, clock::now, idleMs) { fellBehind += it }.also { opened += it }

    private fun ConvertedPicture.ready(maxHeight: Int = 1080, soundUs: Long? = null) =
        apply { prepare(maxHeight, null, soundUs) }

    /** A run that has ended has also said how slow it was. */
    private fun FakePictureEngine.holdsCodecsFor(runs: Int) {
        val deadline = System.currentTimeMillis() + 10_000
        while (open.get() != runs && System.currentTimeMillis() < deadline) Thread.sleep(10)
        assertEquals("runs that hold codecs", runs, open.get())
    }

    private fun times(piece: ByteArray): Pair<Long, Int> {
        val tfdt = piece.indexOfAscii("tfdt")
        val trun = piece.indexOfAscii("trun")
        val at = (0 until 8).fold(0L) { sum, i -> (sum shl 8) or (piece[tfdt + 8 + i].toLong() and 0xFF) }
        val count = (0 until 4).fold(0) { sum, i -> (sum shl 8) or (piece[trun + 8 + i].toInt() and 0xFF) }
        return at to count
    }

    private fun ByteArray.indexOfAscii(name: String): Int = String(this, Charsets.ISO_8859_1).indexOf(name)

    @Test
    fun `it says its length and its codec before anybody asks for a piece`() {
        val picture = picture(FakePictureEngine()).ready()

        assertEquals("avc1.42001F", picture.codecs)
        assertEquals(1920 to 1080, picture.width to picture.height)
        assertEquals(List(5) { VideoSegment(it * 4_000L, 4_000) }, picture.timeline)
        assertTrue(picture.init().indexOfAscii("avcC") > 0)
    }

    @Test
    fun `every piece begins where it should and holds its four seconds`() {
        val picture = picture(FakePictureEngine()).ready()

        assertEquals(List(5) { it * 4_000L to 100 }, List(5) { times(picture.segment(it, none)) })
    }

    @Test
    fun `an encoder that gives its key frame late moves the cut, and nothing is lost`() {
        val picture = picture(FakePictureEngine(keyAfter = 3)).ready()

        val pieces = List(5) { times(picture.segment(it, none)) }
        assertEquals(listOf(0L, 4_120, 8_120, 12_120, 16_120), pieces.map { it.first })
        assertEquals(500, pieces.sumOf { it.second })
    }

    @Test
    fun `an encoder that gives no more key frames is found out`() {
        val picture = picture(FakePictureEngine(keyAfter = 10_000))

        assertEquals(Reason.CANNOT_BE_READ, assertThrows(CannotConvert::class.java) { picture.ready() }.why)
    }

    @Test
    fun `the sound says how long it is when it lasts longer`() {
        val picture = picture(FakePictureEngine()).ready(soundUs = 22_500_000)

        assertEquals(VideoSegment(20_000, 2_500), picture.timeline.last())
    }

    @Test
    fun `every piece that is told can be had, however little longer the sound lasts`() {
        listOf(0L, 20, 100, 400, 499, 500, 501, 900, 3_999).forEach { longerMs ->
            val soundUs = 20_000_000 + longerMs * 1_000
            val film = { picture(FakePictureEngine(lastsUs = 20_000_000)).ready(soundUs = soundUs) }
            val told = film().timeline
            assertEquals("$longerMs", 20_000 + longerMs, told.sumOf { it.durationMs })

            film().run { told.indices.forEach { assertEquals(it * 4_000L, times(segment(it, none)).first) } }
            film().run { assertEquals(told.last().startMs, times(segment(told.lastIndex, none)).first) }
        }
    }

    @Test
    fun `pictures in a last bit that is too short for a piece go with the one before`() {
        val picture = picture(FakePictureEngine()).ready(soundUs = 20_280_000)

        assertEquals(listOf(4_000L, 4_000, 4_000, 4_000, 4_280), picture.timeline.map { it.durationMs })
        assertEquals(List(4) { it * 4_000L to 100 } + (16_000L to 107), List(5) { times(picture.segment(it, none)) })
    }

    @Test
    fun `with no length at all it says so`() {
        val picture = picture(FakePictureEngine(PictureProbe("video/hevc", 1920, 1080, UNKNOWN_US)))

        assertEquals(Reason.CANNOT_BE_READ, assertThrows(CannotConvert::class.java) { picture.ready() }.why)
    }

    @Test
    fun `a jump begins a new run there`() {
        val engine = FakePictureEngine(PictureProbe("video/hevc", 1920, 1080, 4_000_000_000), clock)
        val picture = picture(engine).ready()

        assertEquals(2_000_000L to 100, times(picture.segment(500, none)))
        assertEquals(listOf(0L, 2_000_000_000L), engine.plans.map { it.startUs })
    }

    @Test
    fun `it does not run on for ever while nobody asks`() {
        val engine = FakePictureEngine(PictureProbe("video/hevc", 1920, 1080, 4_000_000_000), clock)
        picture(engine).ready()

        Thread.sleep(300)
        assertTrue("it worked for ${clock.now()}ms", clock.now() < 5 * 400)
    }

    @Test
    fun `when nobody asks for long it lets its codecs go, and goes on where it was`() {
        val lines = CopyOnWriteArrayList<String>()
        Diag.sink = Diag.Sink { _, _, message, _ -> lines += message }
        val engine = FakePictureEngine(PictureProbe("video/hevc", 1920, 1080, 4_000_000_000), clock)
        val picture = picture(engine, idleMs = 100).ready()
        engine.holdsCodecsFor(runs = 0)

        assertEquals(List(6) { it * 4_000L to 100 }, List(6) { times(picture.segment(it, none)) })
        assertEquals(listOf(0L, 16_000_000L), engine.plans.map { it.startUs }.take(2))
        assertTrue("$lines", lines.none { "seek served" in it })
    }

    @Test
    fun `the first piece after a jump is not counted as slow, because the codecs open for it`() {
        val film = PictureProbe("video/hevc", 1920, 1080, 4_000_000_000)
        val engine = FakePictureEngine(film, clock) { plan, atUs ->
            val isTheSecondPiece = atUs > plan.startUs + 4_000_000
            if (plan.startUs > 0 && isTheSecondPiece) Thread.sleep(10_000)
            if (plan.startUs > 0) 0.5 else 10.0
        }
        val picture = picture(engine).ready()

        listOf(100, 200, 300, 400).forEach { picture.segment(it, none) }
        engine.holdsCodecsFor(runs = 1)
        assertEquals(emptyList<String>(), fellBehind.toList())
    }

    @Test
    fun `other parameters after a jump go with the picture itself`() {
        val engine = FakePictureEngine(PictureProbe("video/hevc", 1920, 1080, 4_000_000_000), clock)
            .apply { changesItsMind = true }
        val picture = picture(engine).ready()
        val inTheHead = picture.init()

        val other = String(FakePictureEngine.OTHER_PPS, Charsets.ISO_8859_1)
        assertTrue(other !in String(picture.segment(1, none), Charsets.ISO_8859_1))
        assertTrue(other in String(picture.segment(500, none), Charsets.ISO_8859_1))
        assertArrayEquals(inTheHead, picture.init())
    }

    @Test
    fun `too slow for 1080p, so it becomes 720p, and that is remembered`() {
        val slowAt1080 = { plan: ConvertPlan, _: Long -> if (plan.shape.rung == 1080) 0.5 else 2.0 }
        val first = picture(FakePictureEngine(clock = clock, speed = slowAt1080)).ready()
        assertEquals(720, first.height)
        first.close()

        val again = FakePictureEngine(clock = WorkClock(), speed = slowAt1080)
        assertEquals(720, picture(again).ready().height)
        assertEquals(listOf(720), again.plans.map { it.shape.rung })
    }

    @Test
    fun `a slow source is not taken for a slow phone`() {
        val slowly = { FakePictureEngine(clock = clock, readShare = 0.95) { _, _ -> 0.6 } }
        val picture = picture(slowly()).ready()
        assertEquals(1080, picture.height)
        List(5) { picture.segment(it, none) }
        assertEquals(emptyList<String>(), fellBehind.toList())
        picture.close()

        assertEquals("and nothing is remembered", 1080, picture(slowly()).ready().height)
    }

    @Test
    fun `a slow phone is found out also where reading takes half of the time`() {
        val slowAt1080 = { plan: ConvertPlan, _: Long -> if (plan.shape.rung == 1080) 0.5 else 2.0 }

        assertEquals(720, picture(FakePictureEngine(clock = clock, readShare = 0.5, speed = slowAt1080)).ready().height)
    }

    @Test
    fun `480p is tried before it gives up, and then it says that the phone is too slow`() {
        val engine = FakePictureEngine(clock = clock) { _, _ -> 0.4 }

        assertEquals(Reason.TOO_SLOW, assertThrows(CannotConvert::class.java) { picture(engine).ready() }.why)
        assertEquals(listOf(1080, 720, 480), engine.plans.map { it.shape.rung })
    }

    @Test
    fun `an encoder that does not take 1080p gets 720p, and is asked again for the next film`() {
        val engine = { FakePictureEngine { plan, _ -> if (plan.shape.rung > 720) refuse(plan) else 10.0 } }
        assertEquals(720, picture(engine()).ready().height)

        val next = engine()
        assertEquals(720, picture(next).ready().height)
        assertEquals(listOf(1080, 720), next.plans.map { it.shape.rung })
    }

    @Test
    fun `an encoder that takes no shape at all is not called slow`() {
        val engine = FakePictureEngine { plan, _ -> refuse(plan) }

        assertEquals(Reason.CANNOT_BE_READ, assertThrows(CannotConvert::class.java) { picture(engine).ready() }.why)
        assertEquals(listOf(1080, 720, 480), engine.plans.map { it.shape.rung })
    }

    private fun refuse(plan: ConvertPlan): Nothing =
        throw ShapeRefused(plan.shape, IllegalArgumentException("not a size of mine"))

    @Test
    fun `films opened together are tried one after the other`() {
        val isTried = CountDownLatch(1)
        val mayGoOn = CountDownLatch(1)
        val first = FakePictureEngine { _, atUs ->
            if (atUs == 2_000_000L) isTried.countDown().also { mayGoOn.await() }
            10.0
        }
        val next = FakePictureEngine()
        val both = listOf(first, next).map { engine ->
            val picture = picture(engine)
            thread { picture.ready() }.also { if (engine === first) isTried.await() }
        }

        Thread.sleep(300)
        val triedMeanwhile = next.plans.size
        mayGoOn.countDown()
        both.forEach { it.join() }
        assertEquals(0 to 1, triedMeanwhile to next.plans.size)
    }

    @Test
    fun `too slow beside another film says nothing of the phone`() {
        val slowAt1080 = { plan: ConvertPlan, _: Long -> if (plan.shape.rung == 1080) 0.5 else 2.0 }
        picture(FakePictureEngine()).ready()
        assertEquals(720, picture(FakePictureEngine(clock = clock, speed = slowAt1080)).ready().height)
        opened.forEach { it.close() }

        assertEquals(1080, picture(FakePictureEngine(clock = clock)).ready().height)
    }

    @Test
    fun `beside another film the smallest shape is never refused`() {
        picture(FakePictureEngine(PictureProbe("video/hevc", 1920, 1080, 4_000_000_000))).ready()

        assertEquals(480, picture(FakePictureEngine(clock = clock) { _, _ -> 0.4 }).ready().height)
    }

    @Test
    fun `pieces that are slow beside another film are not told`() {
        val engine = FakePictureEngine(clock = clock) { _, atUs -> if (atUs < 4_200_000) 3.0 else 0.6 }
        picture(FakePictureEngine(PictureProbe("video/hevc", 1920, 1080, 4_000_000_000))).ready()
        val picture = picture(engine).ready()

        List(5) { picture.segment(it, none) }
        assertEquals(emptyList<String>(), fellBehind.toList())
    }

    @Test
    fun `just real time is good enough for the last one`() {
        val engine = FakePictureEngine(clock = clock) { _, _ -> 1.05 }

        assertEquals(480, picture(engine).ready().height)
    }

    @Test
    fun `three slow pieces in a row are told once`() {
        val engine = FakePictureEngine(clock = clock) { _, atUs -> if (atUs < 4_200_000) 3.0 else 0.6 }
        val picture = picture(engine).ready()

        List(5) { picture.segment(it, none) }
        assertEquals(1, fellBehind.size)
    }

    @Test
    fun `a hot phone is told too, but not within the first pieces`() {
        val film = PictureProbe("video/hevc", 3840, 2160, 60_000_000)
        val picture = picture(FakePictureEngine(film, clock)).ready()
        hot = true

        List(3) { picture.segment(it, none) }
        List(12) { picture.segment(it, none) }
        assertEquals(listOf("the phone is too hot"), fellBehind.toList())
    }
}
