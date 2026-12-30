package com.dewijones92.totum.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LinkCarriesTest {

    private val offered = listOf(
        LinkRung(1080, 4_000),
        LinkRung(720, 2_500),
        LinkRung(480, 1_200),
        LinkRung(360, 700),
    )

    @Test
    fun `a picture fits when it takes at most three quarters of the link`() {
        assertTrue(LinkCarries.fits(kbps = 3_000, measuredKbps = 4_000))
        assertFalse(LinkCarries.fits(kbps = 3_001, measuredKbps = 4_000))
    }

    @Test
    fun `the best is the tallest that fits, and the lightest when none does`() {
        assertEquals(1080, LinkCarries.best(offered, 6_000)?.rung?.height)
        assertEquals(720, LinkCarries.best(offered, 5_000)?.rung?.height)
        assertEquals(360, LinkCarries.best(offered, 100)?.rung?.height)
        assertNull(LinkCarries.best(emptyList(), 5_000))
    }

    @Test
    fun `after stalls it goes straight to the one that fits`() {
        assertEquals(480, LinkCarries.lowerAfterStalls(offered, PictureRung(1080), 1_700)?.rung?.height)
    }

    @Test
    fun `after stalls it goes lower even when the measured speed says the picture fits`() {
        assertEquals(720, LinkCarries.lowerAfterStalls(offered, PictureRung(1080), 90_000)?.rung?.height)
    }

    @Test
    fun `after stalls with nothing measured it goes down one`() {
        assertEquals(720, LinkCarries.lowerAfterStalls(offered, PictureRung(1080), null)?.rung?.height)
    }

    @Test
    fun `at the lowest picture there is nowhere to go`() {
        assertNull(LinkCarries.lowerAfterStalls(offered, PictureRung(360), 100))
    }

    @Test
    fun `a stream's own size and length say what it takes, else its height does`() {
        assertEquals(2_000, LinkCarries.kbpsOf("https://cdn.test/v?dur=100.0&clen=25000000", 1080))
        assertEquals(4_000, LinkCarries.kbpsOf("https://cdn.test/v.m3u8", 1080))
        assertEquals(4_000, LinkCarries.kbpsOf("https://cdn.test/v?clen=5&dur=0", 1080))
    }
}
