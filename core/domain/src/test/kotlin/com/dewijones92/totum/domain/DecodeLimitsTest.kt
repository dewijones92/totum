package com.dewijones92.totum.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DecodeLimitsTest {

    private val av1 = "av01.0.12M.08"
    private val vp9 = "vp09.00.51.08"
    private val avc = "avc1.640028"
    private val now = 1_000_000L

    private val limits = DecodeLimits()

    private fun starveAv1At2160p60AtDoubleSpeed() = limits.noteStarved(av1, PictureRung(2160, 60), 2.0f, now)

    @Test
    fun `a codec that starved the decoder at a rung and speed is refused there`() {
        starveAv1At2160p60AtDoubleSpeed()

        assertTrue(limits.refuses(av1, PictureRung(2160, 60), 2.0f, now))
    }

    @Test
    fun `it is refused at a faster speed too, and not at a slower one`() {
        starveAv1At2160p60AtDoubleSpeed()

        assertTrue(limits.refuses(av1, PictureRung(2160, 60), 2.5f, now))
        assertFalse(limits.refuses(av1, PictureRung(2160, 60), 1.0f, now))
    }

    @Test
    fun `a failure at normal speed is refused at double speed, which halves the headroom`() {
        limits.noteStarved(av1, PictureRung(2160, 60), 1.0f, now)

        assertTrue(limits.refuses(av1, PictureRung(2160, 60), 2.0f, now))
    }

    @Test
    fun `a different codec is not refused`() {
        starveAv1At2160p60AtDoubleSpeed()

        assertFalse(limits.refuses(vp9, PictureRung(2160, 60), 2.0f, now))
        assertFalse(limits.refuses(avc, PictureRung(2160, 60), 2.0f, now))
    }

    @Test
    fun `a lower height and a lower frame rate are not refused, a harder rung is`() {
        starveAv1At2160p60AtDoubleSpeed()

        assertFalse(limits.refuses(av1, PictureRung(1440, 60), 2.0f, now))
        assertFalse(limits.refuses(av1, PictureRung(2160, 30), 2.0f, now))
        assertTrue(limits.refuses(av1, PictureRung(4320, 60), 2.0f, now))
    }

    @Test
    fun `the codec is its family, not the whole string`() {
        starveAv1At2160p60AtDoubleSpeed()

        assertTrue(limits.refuses("av01.0.13M.10", PictureRung(2160, 60), 2.0f, now))
        assertEquals("av01", DecodeLimits.familyOf("av01.0.12M.08"))
        assertEquals("?", DecodeLimits.familyOf(null))
    }

    @Test
    fun `the speed bands halve the headroom per band`() {
        assertEquals(1, DecodeLimits.speedBand(1.0f))
        assertEquals(1, DecodeLimits.speedBand(1.25f))
        assertEquals(2, DecodeLimits.speedBand(1.5f))
        assertEquals(2, DecodeLimits.speedBand(2.0f))
        assertEquals(3, DecodeLimits.speedBand(2.5f))
    }

    @Test
    fun `a refused rung caps what is on offer at the best one that is not refused`() {
        starveAv1At2160p60AtDoubleSpeed()
        val offered = listOf(
            DecodeCandidate(av1, PictureRung(2160, 60)),
            DecodeCandidate(av1, PictureRung(1440, 60)),
            DecodeCandidate(av1, PictureRung(1080, 60)),
            DecodeCandidate(avc, PictureRung(1080, 30)),
        )

        assertEquals(PictureCeiling(1440, null), limits.ceilingFor(offered, 2.0f, now))
    }

    @Test
    fun `a different codec at the same height still counts as on offer`() {
        starveAv1At2160p60AtDoubleSpeed()
        val offered = listOf(
            DecodeCandidate(av1, PictureRung(2160, 60)),
            DecodeCandidate(vp9, PictureRung(2160, 60)),
            DecodeCandidate(avc, PictureRung(1080, 60)),
        )

        assertEquals(PictureCeiling(2160, null), limits.ceilingFor(offered, 2.0f, now))
    }

    @Test
    fun `nothing is capped when nothing on offer was refused`() {
        starveAv1At2160p60AtDoubleSpeed()
        val offered = listOf(DecodeCandidate(avc, PictureRung(1080, 60)))

        assertNull(limits.ceilingFor(offered, 2.0f, now))
        assertNull(DecodeLimits().ceilingFor(offered, 2.0f, now))
    }

    @Test
    fun `when everything on offer was refused the lowest rung still plays`() {
        limits.noteStarved(av1, PictureRung(720, 30), 1.0f, now)
        val offered = listOf(
            DecodeCandidate(av1, PictureRung(1080, 30)),
            DecodeCandidate(av1, PictureRung(720, 30)),
        )

        assertEquals(PictureCeiling(720, 30), limits.ceilingFor(offered, 1.0f, now))
    }

    @Test
    fun `a failure is forgotten after the time to live`() {
        starveAv1At2160p60AtDoubleSpeed()

        assertTrue(limits.refuses(av1, PictureRung(2160, 60), 2.0f, now + DecodeLimits.TTL_MS - 1))
        assertFalse(limits.refuses(av1, PictureRung(2160, 60), 2.0f, now + DecodeLimits.TTL_MS + 1))
    }

    @Test
    fun `what was learned survives a restart`() {
        starveAv1At2160p60AtDoubleSpeed()
        limits.noteStarved(vp9, PictureRung(1440, null), 1.0f, now)

        val restored = DecodeLimits.restore(limits.export())

        assertTrue(restored.refuses(av1, PictureRung(2160, 60), 2.0f, now))
        assertTrue(restored.refuses(vp9, PictureRung(1440, null), 1.5f, now))
        assertFalse(restored.refuses(avc, PictureRung(2160, 60), 2.0f, now))
    }

    @Test
    fun `unreadable saved lines are ignored, the readable ones kept`() {
        val text = "${DecodeLimits.TRUSTED_MARK}\ngarbage\nav01|2160|60|2|$now\n|||\nav01|x|60|2|$now\n"

        val restored = DecodeLimits.restore(text)

        assertTrue(restored.refuses(av1, PictureRung(2160, 60), 2.0f, now))
    }

    @Test
    fun `limits saved before the off-screen fix are not trusted and are counted`() {
        val saved = "av01|1080|25|2|$now\navc1|360|30|2|$now\n"

        val restored = DecodeLimits.restore(saved)

        assertFalse(restored.refuses(av1, PictureRung(1080, 25), 2.0f, now))
        assertEquals("none", restored.explain(2.0f, now))
        assertEquals(2, DecodeLimits.legacyEntryCount(saved))
    }

    @Test
    fun `limits saved by this version are trusted and not counted as legacy`() {
        starveAv1At2160p60AtDoubleSpeed()
        val saved = limits.export()

        assertEquals(0, DecodeLimits.legacyEntryCount(saved))
        assertEquals(0, DecodeLimits.legacyEntryCount(""))
        assertTrue(DecodeLimits.restore(saved).refuses(av1, PictureRung(2160, 60), 2.0f, now))
    }

    @Test
    fun `the explanation names what is refused and at which speed`() {
        starveAv1At2160p60AtDoubleSpeed()

        val text = limits.explain(2.0f, now)

        assertTrue(text, "av01 2160p60" in text)
        assertTrue(text, "2x" in text)
        assertEquals("none", DecodeLimits().explain(2.0f, now))
    }

    @Test
    fun `a ceiling is the tighter of two`() {
        assertEquals(PictureCeiling(1080, 30), PictureCeiling(1440, 30).tighter(PictureCeiling(1080, null)))
        assertEquals(PictureCeiling(1440, 30), PictureCeiling(1440, 60).tighter(PictureCeiling(2160, 30)))
        assertEquals(PictureCeiling(720, null), PictureCeiling(720, null).tighter(null))
    }
}
