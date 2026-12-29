package com.dewijones92.totum.playback.cast.tv

import org.junit.Assert.assertEquals
import org.junit.Test

class TvStayTest {

    @Test
    fun `mine is only what says so, and a visit ends by the clock of whoever reads it`() {
        assertEquals(TvStay.Mine, TvStay.of("mine", 15_552_000, NOW))
        assertEquals(TvStay.Visit(NOW + 60_000), TvStay.of("visit", 60, NOW))
    }

    @Test
    fun `what is not understood is a visit, never longer than a day, and over when no time is named`() {
        assertEquals(TvStay.Visit(NOW + 60_000), TvStay.of("Mine", 60, NOW))
        assertEquals(TvStay.Visit(NOW), TvStay.of(null, null, NOW))
        assertEquals(TvStay.Visit(NOW), TvStay.of("visit", -5, NOW))
        assertEquals(TvStay.Visit(NOW + 86_400_000), TvStay.of("visit", Long.MAX_VALUE, NOW))
    }

    private companion object {
        const val NOW = 1_000_000L
    }
}
