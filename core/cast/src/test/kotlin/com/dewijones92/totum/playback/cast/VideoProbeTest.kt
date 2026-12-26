package com.dewijones92.totum.playback.cast

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.ByteBuffer

class VideoProbeTest {

    private fun fixture(name: String): File =
        File(checkNotNull(javaClass.getResource("/cast/$name")).toURI())

    private fun fileReader(file: File) = RangeReader { span -> LocalRanges.bytes(file, span) }

    @Test
    fun `a downloaded HEVC MKV is cut for the TV as it asks, read straight from the file`() {
        val found = VideoProbe.of(fileReader(fixture("hevc-audio-first.mkv")), "test")

        val video = (found as FoundVideo.Remuxed).video
        assertTrue(video.codecs, video.codecs.startsWith("hev1."))
        assertEquals(4, video.timeline.size)
        assertTrue(video.segment(0, fileReader(fixture("hevc-audio-first.mkv"))).isNotEmpty())
    }

    /** A real small film with its mdat said to be [mdatSize] long: only the bytes that are asked for are made. */
    private fun filmWithItsIndexLast(mdatSize: Long): RangeReader {
        val film = fixture("avc-bframes-moov-faststart.mp4").readBytes()
        val boxes = Mp4Layout.boxes(film, 0, film.size).associateBy { it.type }
        fun bytesOf(type: String) = boxes.getValue(type).let { film.copyOfRange(it.start, it.end) }
        val ftyp = bytesOf("ftyp")
        val moov = bytesOf("moov")
        val mdat = if (mdatSize < 1L shl 32) {
            ByteBuffer.allocate(8).putInt(mdatSize.toInt()).put("mdat".toByteArray())
        } else {
            ByteBuffer.allocate(16).putInt(1).put("mdat".toByteArray()).putLong(mdatSize)
        }
        val start = ftyp + mdat.array()
        val moovAt = ftyp.size + mdatSize
        return RangeReader { span ->
            ByteArray((minOf(span.last + 1, moovAt + moov.size) - span.first).toInt()) { i ->
                val at = span.first + i
                when {
                    at < start.size -> start[at.toInt()]
                    at < moovAt -> 0
                    else -> moov[(at - moovAt).toInt()]
                }
            }
        }
    }

    @Test
    fun `a film of any length with its index last is cut for the TV`() {
        listOf(1_000_000_000L, 3_000_000_000L, 4_200_000_000L, 5_000_000_000L, 7_500_000_000L).forEach { mdatSize ->
            val found = VideoProbe.of(filmWithItsIndexLast(mdatSize), "test")

            assertTrue("$mdatSize bytes: $found", found is FoundVideo.Remuxed)
        }
    }

    @Test
    fun `the boxes of a film stop at one that is longer than the bytes at hand`() {
        listOf(3_000_000_000L, 7_500_000_000L).forEach { mdatSize ->
            val head = filmWithItsIndexLast(mdatSize).read(ByteSpan(0, StreamLayouts.HEAD_BYTES - 1))

            val boxes = Mp4Layout.boxes(head, 0, head.size).toList()

            assertEquals(listOf("ftyp", "mdat"), boxes.map { it.type })
            assertTrue("it ends past the bytes at hand", boxes.last().end > head.size)
        }
    }

    @Test
    fun `a file whose layout cannot be followed is one that cannot be read, not a failure of its own`() {
        val head = filmWithItsIndexLast(1_000_000_000L).read(ByteSpan(0, StreamLayouts.HEAD_BYTES - 1))
        val astray = RangeReader { span -> if (span.first == 0L) head else throw IndexOutOfBoundsException("astray") }

        val failure = runCatching { VideoProbe.of(astray, "test") }.exceptionOrNull()

        assertTrue("$failure", failure is UnreadableLayout)
    }

    @Test
    fun `sound in pieces with an index has no picture, and a film in pieces has one whichever track comes first`() {
        val sound = soundInPieces()
        val film = fixture("avc-fragmented-sidx.mp4").readBytes()

        assertTrue(VideoProbe.of(bytes(sound), "sound") is FoundVideo.NoPicture)
        assertTrue(VideoProbe.of(bytes(film), "film") is FoundVideo.Fragmented)
        assertTrue(VideoProbe.of(bytes(withItsSoundFirst(film, sound)), "sound first") is FoundVideo.Fragmented)
    }

    private fun bytes(file: ByteArray) = RangeReader { span ->
        file.copyOfRange(span.first.toInt(), minOf(span.last + 1, file.size.toLong()).toInt())
    }

    private fun withItsSoundFirst(film: ByteArray, sound: ByteArray): ByteArray {
        val (start, moov, rest) = around(film, "moov")
        val track = around(around(sound, "moov").second.drop(8).toByteArray(), "trak").second
        val inside = track + moov.copyOfRange(8, moov.size)
        return start + Boxes.box("moov", inside) + rest
    }

    private fun around(file: ByteArray, type: String): Triple<ByteArray, ByteArray, ByteArray> {
        val box = Mp4Layout.boxes(file, 0, file.size).first { it.type == type }
        val after = file.copyOfRange(box.end, file.size)
        return Triple(file.copyOf(box.start), file.copyOfRange(box.start, box.end), after)
    }

    @Test
    fun `a file that is not video says so rather than failing`() {
        val text = File.createTempFile("not-video", ".txt").apply {
            writeText("hello")
            deleteOnExit()
        }

        assertTrue(VideoProbe.of(fileReader(text), "test") is FoundVideo.NoPicture)
    }
}
