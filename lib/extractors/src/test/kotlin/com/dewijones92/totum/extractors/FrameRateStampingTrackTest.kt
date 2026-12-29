package com.dewijones92.totum.extractors

import androidx.media3.common.C
import androidx.media3.common.DataReader
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.ParsableByteArray
import androidx.media3.extractor.TrackOutput
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Test

class FrameRateStampingTrackTest {

    private class Recording : TrackOutput {
        val formats = mutableListOf<Format>()
        val events = mutableListOf<String>()
        private val data = java.io.ByteArrayOutputStream()
        val samples = mutableListOf<Pair<Long, ByteArray>>()
        val bytesWritten: Int get() = data.size()
        val everyByte: ByteArray get() = data.toByteArray()

        override fun format(format: Format) {
            formats += format
            events += "format"
        }

        override fun sampleData(input: DataReader, length: Int, allowEndOfInput: Boolean, sampleDataPart: Int): Int {
            val bytes = ByteArray(length)
            val read = input.read(bytes, 0, length)
            data.write(bytes, 0, read)
            return read
        }

        override fun sampleData(data: ParsableByteArray, length: Int, sampleDataPart: Int) {
            val bytes = ByteArray(length)
            data.takeInto(bytes, 0, length)
            this.data.write(bytes)
        }

        override fun sampleMetadata(
            timeUs: Long,
            flags: Int,
            size: Int,
            offset: Int,
            cryptoData: TrackOutput.CryptoData?,
        ) {
            val all = data.toByteArray()
            val end = all.size - offset
            samples += timeUs to all.copyOfRange(end - size, end)
            events += "sample"
        }
    }

    private val av1 = Format.Builder().setSampleMimeType(MimeTypes.VIDEO_AV1).setWidth(1920).setHeight(1080).build()

    private fun TrackOutput.frame(index: Int, everyUs: Long = 16_667) {
        val bytes = ByteArray(10 + index) { index.toByte() }
        sampleData(ParsableByteArray(bytes), bytes.size)
        sampleMetadata(index * everyUs, if (index == 0) C.BUFFER_FLAG_KEY_FRAME else 0, bytes.size, 0, null)
    }

    @Test
    fun `the decoder's first format already carries the frame rate, and every frame arrives intact and in order`() {
        val out = Recording()
        val track = FrameRateStampingTrack(out)
        track.format(av1)
        repeat(15) { track.frame(it) }

        assertEquals("format", out.events.first())
        assertEquals(1, out.formats.size)
        assertEquals(60f, out.formats.single().frameRate, 0.001f)
        assertEquals((0 until 15).map { it * 16_667L }, out.samples.map { it.first })
        out.samples.forEachIndexed { i, (_, bytes) -> assertArrayEquals(ByteArray(10 + i) { i.toByte() }, bytes) }
    }

    @Test
    fun `a container that states its rate is passed straight through`() {
        val out = Recording()
        val track = FrameRateStampingTrack(out)
        track.format(av1.buildUpon().setFrameRate(25f).build())
        track.frame(0)

        assertEquals(listOf("format", "sample"), out.events)
        assertEquals(25f, out.formats.single().frameRate, 0.001f)
    }

    @Test
    fun `a stream that ends before enough frames still gets its format and frames`() {
        val out = Recording()
        val track = FrameRateStampingTrack(out)
        track.format(av1)
        repeat(3) { track.frame(it) }
        assertEquals(emptyList<String>(), out.events)

        track.flush("the stream ended first")

        assertEquals(listOf("format", "sample", "sample", "sample"), out.events)
        assertEquals(Format.NO_VALUE.toFloat(), out.formats.single().frameRate, 0.001f)
    }

    @Test
    fun `a seek before judging drops the held frames but still gives the format`() {
        val out = Recording()
        val track = FrameRateStampingTrack(out)
        track.format(av1)
        repeat(3) { track.frame(it) }

        track.forget("a seek came first")

        assertEquals(listOf("format"), out.events)
    }

    private class TransportStream(private val track: TrackOutput, private val frames: List<ByteArray>) {
        private val all = frames.reduce(ByteArray::plus)
        private val ends = frames.runningFold(0) { at, frame -> at + frame.size }.drop(1)
        private var written = 0
        private var told = 0

        fun bytes(count: Int) {
            val chunk = all.copyOfRange(written, minOf(written + count, all.size))
            track.sampleData(ParsableByteArray(chunk), chunk.size)
            written += chunk.size
        }

        fun tellFinishedFrames() {
            while (told < frames.size && ends[told] <= written) {
                val flags = if (told == 0) C.BUFFER_FLAG_KEY_FRAME else 0
                track.sampleMetadata(told * 40_000L, flags, frames[told].size, written - ends[told], null)
                told++
            }
        }
    }

    private fun framesOf(count: Int) = List(count) { i -> ByteArray(150 + i) { b -> (i * 31 + b).toByte() } }

    private fun assertFrames(expected: List<ByteArray>, out: Recording) {
        assertEquals(expected.indices.map { it * 40_000L }, out.samples.map { it.first })
        out.samples.forEachIndexed { i, (_, bytes) -> assertArrayEquals("frame $i", expected[i], bytes) }
    }

    @Test
    fun `a transport stream writes a frame's first bytes before its format, and every frame still arrives whole`() {
        val out = Recording()
        val track = FrameRateStampingTrack(out)
        val frames = framesOf(20)
        val stream = TransportStream(track, frames)
        stream.bytes(157)
        track.format(av1)
        while (out.samples.size < frames.size && out.bytesWritten < frames.sumOf { it.size }) {
            stream.bytes(184)
            stream.tellFinishedFrames()
        }

        assertEquals(25f, out.formats.single().frameRate, 0.001f)
        assertFrames(frames, out)
        assertArrayEquals("no byte lost, repeated or moved", frames.reduce(ByteArray::plus), out.everyByte)
    }

    @Test
    fun `a frame wholly written before its format is still the frame that comes out`() {
        val out = Recording()
        val track = FrameRateStampingTrack(out)
        val frames = framesOf(14)
        val stream = TransportStream(track, frames)
        stream.bytes(frames[0].size + frames[1].size + 20)
        track.format(av1)
        stream.tellFinishedFrames()
        repeat(12) {
            stream.bytes(170)
            stream.tellFinishedFrames()
        }

        assertFrames(frames, out)
    }

    @Test
    fun `a short transport stream that ends before the rate is judged keeps every frame and the tail`() {
        val out = Recording()
        val track = FrameRateStampingTrack(out)
        val frames = framesOf(4)
        val stream = TransportStream(track, frames)
        stream.bytes(100)
        track.format(av1)
        repeat(3) {
            stream.bytes(160)
            stream.tellFinishedFrames()
        }

        track.flush("the stream ended first")

        assertFrames(frames.take(3), out)
        assertArrayEquals(frames.reduce(ByteArray::plus).copyOf(580), out.everyByte)
    }

    @Test
    fun `after a seek in the middle of holding, a transport stream's later frames arrive whole`() {
        val out = Recording()
        val track = FrameRateStampingTrack(out)
        val before = TransportStream(track, framesOf(6))
        before.bytes(157)
        track.format(av1)
        before.bytes(400)
        before.tellFinishedFrames()

        track.forget("a seek came first")
        val frames = framesOf(15)
        val after = TransportStream(track, frames)
        repeat(20) {
            after.bytes(184)
            after.tellFinishedFrames()
        }

        assertEquals(1, out.formats.size)
        assertFrames(frames, out)
    }
}
