package com.dewijones92.totum.playback.cast

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class MkvRemuxTest {

    private fun file(name: String): ByteArray = javaClass.getResourceAsStream("/cast/$name")!!.use { it.readBytes() }

    private fun remux(name: String): Pair<MkvVideo, List<ByteArray>> {
        val bytes = file(name)
        val reader = RangeReader { span ->
            bytes.copyOfRange(
                span.first.toInt(),
                minOf(bytes.size, span.last.toInt() + 1)
            )
        }
        val head = reader.read(ByteSpan(0, StreamLayouts.HEAD_BYTES - 1))
        val mkv = MkvVideo.probe(head, reader) ?: error("no video track")
        val segments = mkv.timeline.indices.map { mkv.segment(it, reader) }
        File("build/tmp/remux-$name.mp4").apply { parentFile.mkdirs() }
            .writeBytes(segments.fold(mkv.init()) { all, segment -> all + segment })
        return mkv to segments
    }

    private fun ByteArray.boxes(type: String): List<Int> =
        (0..size - 4).filter { String(this, it, 4, Charsets.US_ASCII) == type }

    private fun ByteArray.u32(at: Int): Long = (0 until 4).fold(
        0L
    ) { v, k -> (v shl 8) or (this[at + k].toLong() and 0xFF) }

    private fun ByteArray.u64(at: Int): Long = (u32(at) shl 32) or u32(at + 4)

    @Test
    fun `an HEVC MKV whose first track is audio cuts into one segment per keyframe with every frame kept`() {
        val (mkv, segments) = remux("hevc-audio-first.mkv")

        assertTrue(mkv.codecs, mkv.codecs.startsWith("hev1."))
        assertEquals(320 to 180, mkv.width to mkv.height)
        assertEquals(4, segments.size)
        assertEquals(100L, segments.sumOf { it.u32(it.boxes("trun").single() + 8) })
    }

    @Test
    fun `segments sit end to end on the cue timeline`() {
        val (mkv, segments) = remux("hevc-audio-first.mkv")

        val timescale = mkv.init().let { it.u32(it.boxes("mdhd").single() + 4 + 4 + 4 + 4) }
        val decodeStartsMs = segments.map { it.u64(it.boxes("tfdt").single() + 8) * 1000 / timescale }
        mkv.timeline.map { it.startMs }.zip(decodeStartsMs).forEach { (cue, decode) ->
            assertTrue("cue at $cue ms, segment decodes from $decode ms", kotlin.math.abs(cue - decode) <= 1)
        }
        assertEquals(mkv.durationMs, mkv.timeline.sumOf { it.durationMs })
    }

    @Test
    fun `a VP9 WebM with no CodecPrivate remuxes, its sample entry carrying a vpcC the brain builds`() {
        val (mkv, segments) = remux("vp9-320x180.webm")

        assertTrue(mkv.codecs, mkv.codecs.startsWith("vp09.00."))
        assertEquals(320 to 180, mkv.width to mkv.height)
        assertEquals(4, segments.size)
        assertEquals(96L, segments.sumOf { it.u32(it.boxes("trun").single() + 8) })
        val init = mkv.init()
        assertEquals(1, init.boxes("vp09").size)
        assertEquals(1, init.boxes("vpcC").size)
        assertEquals("vpcC is a full box of version 1", 1, init[init.boxes("vpcC").single() + 4].toInt())
    }

    @Test
    fun `an AV1 MKV remuxes, its sample entry carrying the av1C the file already holds`() {
        val (mkv, segments) = remux("av1-320x180.mkv")

        assertTrue(mkv.codecs, mkv.codecs.startsWith("av01.0."))
        assertEquals(320 to 180, mkv.width to mkv.height)
        assertEquals(4, segments.size)
        assertEquals(96L, segments.sumOf { it.u32(it.boxes("trun").single() + 8) })
        val init = mkv.init()
        assertEquals(1, init.boxes("av01").size)
        assertEquals(1, init.boxes("av1C").size)
    }

    @Test
    fun `an AVC MKV remuxes too`() {
        val (mkv, segments) = remux("avc.mkv")

        assertTrue(mkv.codecs, mkv.codecs.startsWith("avc1."))
        assertEquals(100L, segments.sumOf { it.u32(it.boxes("trun").single() + 8) })
    }
}
