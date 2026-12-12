package com.dewijones92.totum.innertube.browse

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.util.Locale

class YouTubeLocaleTest {

    @Test
    fun `British English is asked for as en-GB from GB`() {
        val locale = YouTubeLocale.of(Locale.UK)

        assertEquals("en-GB", locale.hl)
        assertEquals("GB", locale.gl)
        assertEquals("\"hl\":\"en-GB\",\"gl\":\"GB\"", locale.fields())
        assertEquals("hl=en-GB gl=GB", locale.describe())
    }

    @Test
    fun `another language is asked for in English from its own country`() {
        val locale = YouTubeLocale.of(Locale.forLanguageTag("cy-GB"))

        assertEquals("en", locale.hl)
        assertEquals("GB", locale.gl)
    }

    @Test
    fun `no country means no region, and the log says none`() {
        val locale = YouTubeLocale.of(Locale.ENGLISH)

        assertEquals("en", locale.hl)
        assertNull(locale.gl)
        assertEquals("\"hl\":\"en\"", locale.fields())
        assertEquals("hl=en gl=none", locale.describe())
    }

    @Test
    fun `a numeric region such as Latin America is not a country and is left out`() {
        val locale = YouTubeLocale.of(Locale.forLanguageTag("es-419"))

        assertEquals("en", locale.hl)
        assertNull(locale.gl)
    }

    @Test
    fun `the root locale is English with no region`() {
        assertEquals(YouTubeLocale("en", null), YouTubeLocale.of(Locale.ROOT))
    }
}
