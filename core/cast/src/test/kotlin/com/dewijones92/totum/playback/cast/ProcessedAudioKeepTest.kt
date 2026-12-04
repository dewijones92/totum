package com.dewijones92.totum.playback.cast

import com.dewijones92.totum.common.Diag
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.util.concurrent.ConcurrentHashMap

class ProcessedAudioKeepTest {

    private class MemoryKeep(private val room: Int = Int.MAX_VALUE) : SegmentKeep {
        val kept = ConcurrentHashMap<Int, ByteArray>()
        val writes = ConcurrentHashMap<Int, Int>()
        var released = false
        override fun read(segment: Int): ByteArray? = kept[segment]
        override fun write(segment: Int, bytes: ByteArray): Boolean {
            if (kept.size >= room) return false
            kept[segment] = bytes
            writes.merge(segment, 1, Int::plus)
            return true
        }

        override fun release() {
            released = true
        }
    }

    private class Run(val first: Int)

    private class LongFilmEngine(
        override val keep: SegmentKeep?,
        private val total: Int,
        private val perSegmentMs: Long = 0,
    ) : AudioEngine {
        val runs = java.util.Collections.synchronizedList(mutableListOf<Run>())
        override val summary: String get() = "long film"
        override fun probe() = AudioProbe(48_000, 2, 4_011_000L * total)
        override fun silentFrame(format: AacFormat) = byteArrayOf(9, 9, 9)
        override fun transcode(plan: TranscodePlan, sink: TranscodeSink) {
            runs += Run(plan.first)
            for (i in plan.first until total) {
                if (sink.stale()) return
                if (perSegmentMs > 0) Thread.sleep(perSegmentMs)
                val tvEnd = plan.samplesToUs((i + 1) * plan.segmentSamples)
                val bytes = Fmp4Aac.segment(i + 1, i * plan.segmentSamples, listOf(byteArrayOf(i.toByte(), 2, 3)))
                sink.publish(i, bytes, tvEnd, tvEnd)
                sink.waitWhileAhead(i + 1)
            }
            if (sink.stale()) return
            sink.ended(plan.samplesToUs(total * plan.segmentSamples))
        }

        override fun close() = Unit
    }

    private val opened = mutableListOf<ProcessedAudio>()
    private val lines = java.util.Collections.synchronizedList(mutableListOf<String>())
    private var before: Diag.Sink? = null

    @Before
    fun listen() {
        before = Diag.sink
        Diag.sink = Diag.Sink { _, _, message, _ -> lines += message }
    }

    @After
    fun closeAll() {
        opened.forEach { it.close() }
        Diag.sink = before ?: Diag.Sink { _, _, _, _ -> }
    }

    private fun audio(engine: AudioEngine) = ProcessedAudio(engine, "film/t", cuts = false)
        .also {
            it.prepare()
            opened += it
        }

    private fun waitFor(what: String, seconds: Long = 8, ready: () -> Boolean) {
        val until = System.currentTimeMillis() + seconds * 1_000
        while (!ready()) {
            check(System.currentTimeMillis() < until) { "gave up waiting for $what" }
            Thread.sleep(10)
        }
    }

    @Test
    fun `with a keep the whole track is made in one run, so a skip anywhere is served from it without a new run`() {
        val keep = MemoryKeep()
        val engine = LongFilmEngine(keep, total = 40)
        val audio = audio(engine)

        audio.segment(0)
        waitFor("the whole track to be kept") { keep.kept.size == 40 }
        val skipped = audio.segment(25)
        val back = audio.segment(1)

        assertTrue(skipped.isNotEmpty() && back.isNotEmpty())
        assertEquals("one run did it all", listOf(0), engine.runs.map { it.first })
    }

    @Test
    fun `a keep that cannot take more drops back to the throttled run, which stays a few segments ahead`() {
        val keep = MemoryKeep(room = 2)
        val engine = LongFilmEngine(keep, total = 40)
        val audio = audio(engine)

        audio.segment(0)
        audio.segment(1)
        audio.segment(2)
        Thread.sleep(300)

        assertTrue("kept ${keep.kept.size}", keep.kept.size <= 2)
        assertEquals(listOf(0), engine.runs.map { it.first })
        val ahead = audio.segment(2)
        assertTrue(ahead.isNotEmpty())
    }

    @Test
    fun `a jump past the head starts a run there, then the gap behind it is filled, and no segment is made twice`() {
        val keep = MemoryKeep()
        val engine = LongFilmEngine(keep, total = 40, perSegmentMs = 15)
        val audio = audio(engine)

        audio.segment(0)
        audio.segment(30)
        waitFor("every segment to be kept") { keep.kept.size == 40 }

        assertEquals("segments written more than once", emptyMap<Int, Int>(), keep.writes.filterValues { it > 1 })
        assertTrue("runs ${engine.runs.map { it.first }}", engine.runs.size >= 2)
    }

    @Test
    fun `every seek logs its segment and whether the audio came from the cache or a fresh run`() {
        val keep = MemoryKeep()
        val engine = LongFilmEngine(keep, total = 40)
        val audio = audio(engine)
        audio.segment(0)
        waitFor("the whole track to be kept") { keep.kept.size == 40 }

        audio.segment(25)

        val said = lines.toList().filter { "seek served" in it && "segment 25" in it }
        assertEquals(said.toString(), 1, said.size)
        assertTrue(said.single(), "audio from cache" in said.single() && "segment 25" in said.single())
    }

    @Test
    fun `closing the audio lets go of the keep`() {
        val keep = MemoryKeep()
        val audio = audio(LongFilmEngine(keep, total = 3))
        audio.segment(0)

        audio.close()

        assertTrue(keep.released)
    }
}
