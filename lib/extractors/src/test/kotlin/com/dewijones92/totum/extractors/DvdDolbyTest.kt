package com.dewijones92.totum.extractors

import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.DataReader
import androidx.media3.common.util.UnstableApi
import androidx.media3.extractor.DefaultExtractorInput
import androidx.media3.extractor.Extractor
import androidx.media3.extractor.ExtractorInput
import androidx.media3.extractor.ExtractorOutput
import androidx.media3.extractor.PositionHolder
import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.ByteArrayInputStream

/** Which pieces lose the four bytes. The real reader needs Android: `ADvdsDolbyArrivesWholeTest` has it. */
@OptIn(UnstableApi::class)
class DvdDolbyTest {

    /** Reads a packet as Media3's `PsExtractor` does, and keeps the sound that it would pass on. */
    private class Media3 : Extractor {
        val given = mutableListOf<List<Int>>()

        override fun sniff(input: ExtractorInput) = true
        override fun init(output: ExtractorOutput) = Unit
        override fun seek(position: Long, timeUs: Long) = Unit
        override fun release() = Unit
        override fun read(input: ExtractorInput, seekPosition: PositionHolder): Int {
            input.resetPeekPosition()
            val head = ByteArray(6)
            if (!input.peekFully(head, 0, 4, true)) return Extractor.RESULT_END_OF_INPUT
            input.peekFully(head, 4, 2)
            val packet = ByteArray(6 + (head[4].toInt() and 0xFF shl 8 or (head[5].toInt() and 0xFF)))
            if (head[3] == MpgBytes.DOLBY.toByte()) {
                input.readFully(packet, 0, packet.size)
                given += MpgBytes.Packet(packet).inside.map { it.toInt() and 0xFF }
            } else {
                input.skipFully(packet.size)
            }
            return Extractor.RESULT_CONTINUE
        }
    }

    private fun given(vararg pieces: List<Int>): List<List<Int>> {
        val film = MpgBytes.film(
            pieces.map { piece -> MpgBytes.packet(MpgBytes.DOLBY, piece.map(Int::toByte).toByteArray()) },
        )
        val media3 = Media3()
        val extractor = DvdDolby(media3)
        val bytes = ByteArrayInputStream(film)
        val source = DataReader { target, offset, length ->
            bytes.read(target, offset, length).let { if (it < 0) C.RESULT_END_OF_INPUT else it }
        }
        val input = DefaultExtractorInput(source, 0, film.size.toLong())
        while (extractor.read(input, PositionHolder()) == Extractor.RESULT_CONTINUE) Unit
        return media3.given
    }

    @Test
    fun `the four bytes go when a frame begins where they say`() {
        assertEquals(listOf(FRAME, listOf(1, 2) + FRAME), given(FIRST + FRAME, listOf(0x80, 1, 0, 3, 1, 2) + FRAME))
    }

    @Test
    fun `a piece in which no frame begins loses them too, once it is known to be of a DVD`() {
        assertEquals(listOf(FRAME, listOf(5, 6, 7)), given(FIRST + FRAME, listOf(0x80, 0, 0, 0, 5, 6, 7)))
    }

    @Test
    fun `a frame may be cut after its first byte`() {
        assertEquals(listOf(FRAME, listOf(9, 0x0B)), given(FIRST + FRAME, listOf(0x80, 1, 0, 2, 9, 0x0B)))
    }

    @Test
    fun `where no frame begins at the place they say, nothing is taken away`() {
        val wrong = listOf(0x80, 1, 0, 3) + FRAME
        val pastTheEnd = listOf(0x80, 1, 9, 9) + FRAME

        assertEquals(listOf(wrong, pastTheEnd), given(wrong, pastTheEnd))
        assertEquals(listOf(FRAME, wrong), given(FIRST + FRAME, wrong))
    }

    @Test
    fun `sound without the four bytes stays as it is, also when a piece looks as if it had them`() {
        val looksLikeIt = FIRST + FRAME

        assertEquals(listOf(FRAME, looksLikeIt), given(FRAME, looksLikeIt))
    }

    @Test
    fun `of several tracks the first is given, and no subtitle`() {
        val second = listOf(0x81, 1, 0, 1) + FRAME
        val subtitle = listOf(0x20, 0, 0, 0, 8, 8)

        assertEquals(listOf(FRAME, FRAME), given(FIRST + FRAME, second, subtitle, FIRST + FRAME))
        assertEquals("the first in the file", listOf(FRAME, FRAME), given(second, FIRST + FRAME, second))
    }

    @Test
    fun `DTS is not touched`() {
        val dts = listOf(0x88, 1, 0, 1) + FRAME

        assertEquals(listOf(dts), given(dts))
    }

    private companion object {
        val FIRST = listOf(0x80, 1, 0, 1)
        val FRAME = listOf(0x0B, 0x77, 0xAA, 0xBB, 0xCC)
    }
}
