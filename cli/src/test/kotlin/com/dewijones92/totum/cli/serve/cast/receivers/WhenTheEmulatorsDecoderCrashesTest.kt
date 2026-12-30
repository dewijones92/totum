package com.dewijones92.totum.cli.serve.cast.receivers

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WhenTheEmulatorsDecoderCrashesTest {

    private val toldOf = mutableListOf<String>()
    private val tries = mutableListOf<Boolean>()

    private fun done(answers: List<String?>, decoder: List<Decoder>): String? {
        val watch = object : DecoderWatch {
            private var begun = 0

            override fun begin() {
                begun++
            }

            override fun sinceThen() = decoder[begun - 1]
        }
        return onceMoreAfterACrash(watch, { toldOf += it }) { again ->
            tries += again
            answers[tries.size - 1]
        }
    }

    @Test
    fun `a step that is wrong while the decoder crashed is done once more, and that is told`() {
        assertNull(done(listOf("it no longer plays", null), listOf(Decoder.CRASHED, Decoder.RAN_ON)))
        assertEquals(listOf(false, true), tries)
        assertEquals(listOf("it no longer plays"), toldOf)
    }

    @Test
    fun `a step that is wrong without a crash is wrong at once`() {
        assertEquals("it stands", done(listOf("it stands"), listOf(Decoder.RAN_ON)))
        assertEquals(listOf(false), tries)
        assertEquals(emptyList<String>(), toldOf)
    }

    @Test
    fun `a second crash is wrong, and there is no third try`() {
        val wrong = done(listOf("it stops", "it stops"), listOf(Decoder.CRASHED, Decoder.CRASHED)).orEmpty()
        assertTrue(wrong, wrong.startsWith("it stops") && "and in this one" in wrong)
        assertEquals(listOf(false, true), tries)
    }

    @Test
    fun `a second try that is wrong without a crash is wrong too`() {
        val wrong = done(listOf("it stops", "it stands"), listOf(Decoder.CRASHED, Decoder.RAN_ON)).orEmpty()
        assertTrue(wrong, wrong.startsWith("it stands") && "and in this one" !in wrong)
    }

    @Test
    fun `nothing is done again when the log cannot say whether it crashed`() {
        val wrong = done(listOf("it stands"), listOf(Decoder.UNKNOWN)).orEmpty()
        assertTrue(wrong, wrong.startsWith("it stands (unknown"))
        assertEquals(listOf(false), tries)
    }

    @Test
    fun `a step that works is not done again, whatever the decoder did`() {
        assertNull(done(listOf(null), listOf(Decoder.CRASHED)))
        assertEquals(listOf(false), tries)
    }

    @Test
    fun `only a crash after the step began counts, and a log without its beginning says nothing`() {
        val crash = "$TIME E CCodec  : Codec2 component \"c2.goldfish.h264.decoder\" died."
        val began = "$TIME I totum-bench: step 7 begins"
        val other = "$TIME E CCodec  : Codec2 component \"c2.android.aac.decoder\" died."
        assertEquals(Decoder.CRASHED, decoderSince("step 7 begins", "$began\n$crash"))
        assertEquals(Decoder.RAN_ON, decoderSince("step 7 begins", "$crash\n$began"))
        assertEquals(Decoder.RAN_ON, decoderSince("step 7 begins", "$began\n$other"))
        assertEquals(Decoder.UNKNOWN, decoderSince("step 7 begins", crash))
        assertEquals(Decoder.UNKNOWN, decoderSince("step 7 begins", ""))
    }

    @Test
    fun `an item without a place no longer plays, and one that hardly moves stands`() {
        assertTrue(wrongWithTheMove(1_000, null, 4_000).orEmpty().startsWith("it no longer plays"))
        assertEquals("it stands: moved 0ms in 4000ms from 1000ms", wrongWithTheMove(1_000, 1_000, 4_000))
        assertNull(wrongWithTheMove(1_000, 5_000, 4_000))
    }

    private companion object {
        const val TIME = "12-28 18:32:31.339  5005  5100"
    }
}
