package com.dewijones92.totum.extractors

import androidx.media3.extractor.DefaultExtractorInput
import androidx.media3.extractor.Extractor
import androidx.media3.extractor.ExtractorInput
import androidx.media3.extractor.ExtractorOutput
import androidx.media3.extractor.PositionHolder
import org.junit.Assert.assertEquals
import org.junit.Test

/** The real reader needs Android: `ThePhoneConvertsAPictureTest` has it, with real `.mpg` films. */
class StaysAtItsEndTest {

    private val nothing = DefaultExtractorInput({ _, _, _ -> error("unused") }, 0, 0)

    /** As Media3's `PsExtractor` is: each look at the end gives the last picture again. */
    private class AFilmOfThree : Extractor {
        val given = mutableListOf<Int>()
        private var next = 0

        override fun sniff(input: ExtractorInput): Boolean = true
        override fun init(output: ExtractorOutput) = Unit
        override fun read(input: ExtractorInput, seekPosition: PositionHolder): Int {
            if (next < PICTURES) next++
            given += next
            return if (next < PICTURES) Extractor.RESULT_CONTINUE else Extractor.RESULT_END_OF_INPUT
        }

        override fun seek(position: Long, timeUs: Long) {
            next = position.toInt()
        }

        override fun release() = Unit
    }

    @Test
    fun `the end is read once, and once more after a jump`() {
        val film = AFilmOfThree()
        val extractor = StaysAtItsEnd(film)
        fun reads(times: Int) = List(times) { extractor.read(nothing, PositionHolder()) }
        val goesOn = Extractor.RESULT_CONTINUE
        val end = Extractor.RESULT_END_OF_INPUT

        assertEquals(listOf(goesOn, goesOn, end, end, end), reads(5))
        assertEquals(listOf(1, 2, 3), film.given)

        extractor.seek(1, 0)
        assertEquals(listOf(goesOn, end, end), reads(3))
        assertEquals(listOf(1, 2, 3, 2, 3), film.given)
    }

    private companion object {
        const val PICTURES = 3
    }
}
