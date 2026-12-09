package com.dewijones92.totum.playback.cast

import com.dewijones92.totum.playback.cast.PictureStallJudge.Kind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PictureStallDecoderStarvationTest {

    private val judge = PictureStallJudge()

    private fun bufferingWith(at: Long, aheadMs: Long?, rendered: Int = 1_050, dropped: Int = 500) =
        phone(at, rendered, dropped, playing = false, buffering = true, ahead = aheadMs)

    private fun baselined() {
        judge.judge(phone(0, rendered = 1_000, dropped = 0))
        judge.judge(phone(2_000, rendered = 1_020, dropped = 200))
    }

    @Test
    fun `buffering with plenty already loaded ahead is the decoder, so the picture steps down at once`() {
        baselined()

        val verdict = judge.judge(bufferingWith(4_000, aheadMs = 46_464))

        assertEquals(Kind.STEP_DOWN, verdict.kind)
        assertTrue(verdict.decoder)
        assertTrue(verdict.why, "buffering with 46 s loaded: the decoder, not the network" in verdict.why)
    }

    @Test
    fun `buffering with almost nothing loaded is the network and does not step the picture down`() {
        baselined()

        val verdict = judge.judge(bufferingWith(4_000, aheadMs = 400))

        assertEquals(Kind.BUFFERING, verdict.kind)
        assertFalse(verdict.stepDown)
        assertFalse(verdict.decoder)
    }

    @Test
    fun `buffering with an unknown amount loaded is not taken for the decoder`() {
        baselined()

        val verdict = judge.judge(bufferingWith(4_000, aheadMs = null))

        assertEquals(Kind.BUFFERING, verdict.kind)
        assertFalse(verdict.decoder)
    }

    @Test
    fun `buffering before the window has a baseline, as after a seek, is not taken for the decoder`() {
        val verdict = judge.judge(bufferingWith(0, aheadMs = 46_464))

        assertEquals(Kind.BUFFERING, verdict.kind)
        assertFalse(verdict.stepDown)
    }

    @Test
    fun `once it has given up at the lowest rung the decoder starvation does not ask again`() {
        baselined()
        judge.judge(bufferingWith(4_000, aheadMs = 46_464))
        judge.handled(stepped = false)
        baselined()

        val verdict = judge.judge(bufferingWith(8_000, aheadMs = 46_464))

        assertFalse(verdict.stepDown)
    }

    @Test
    fun `after a step down the next starved buffering steps down again`() {
        baselined()
        judge.judge(bufferingWith(4_000, aheadMs = 46_464))
        judge.handled(stepped = true)
        baselined()

        val verdict = judge.judge(bufferingWith(8_000, aheadMs = 30_000))

        assertEquals(Kind.STEP_DOWN, verdict.kind)
    }

    @Test
    fun `the buffering cause is told from how much is loaded ahead`() {
        assertEquals(BufferingCause.Culprit.DECODER, BufferingCause.of(46_464))
        assertEquals(BufferingCause.Culprit.DECODER, BufferingCause.of(BufferingCause.DECODER_AHEAD_MS))
        assertEquals(BufferingCause.Culprit.UNCLEAR, BufferingCause.of(5_000))
        assertEquals(BufferingCause.Culprit.NETWORK, BufferingCause.of(400))
        assertEquals(BufferingCause.Culprit.UNCLEAR, BufferingCause.of(null))
        assertEquals("buffering with 46 s loaded: the decoder, not the network", BufferingCause.describe(46_464))
        assertEquals("buffering with 400 ms loaded: the network", BufferingCause.describe(400))
        assertEquals("buffering with 5000 ms loaded: cause unclear", BufferingCause.describe(5_000))
        assertEquals("buffering with the amount loaded unknown: cause unclear", BufferingCause.describe(null))
    }
}
