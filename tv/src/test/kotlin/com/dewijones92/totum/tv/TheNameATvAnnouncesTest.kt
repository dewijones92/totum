package com.dewijones92.totum.tv

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TheNameATvAnnouncesTest {
    private val television = "\uD83D\uDCFA"

    private fun bytes(text: String) = text.toByteArray().size

    @Test
    fun `a name that fits is left alone`() {
        assertEquals("Living room", announcedName("Living room"))
        assertEquals("客廳電視", announcedName("客廳電視"))
    }

    @Test
    fun `a long name in Latin letters is cut to what the network allows`() {
        assertEquals("a".repeat(NAME_BYTES), announcedName("a".repeat(200)))
    }

    @Test
    fun `a long name in Chinese is cut by its bytes, between two characters`() {
        val said = announcedName("電".repeat(40))

        assertEquals("電".repeat(NAME_BYTES / 3), said)
        assertTrue(bytes(said) <= NAME_BYTES)
    }

    @Test
    fun `an emoji at the edge is there whole or not at all`() {
        val fits = "a".repeat(NAME_BYTES - 4) + television
        assertEquals(fits, announcedName(fits + "b"))

        val tooMuch = "a".repeat(NAME_BYTES - 3)
        assertEquals(tooMuch, announcedName(tooMuch + television))
    }

    @Test
    fun `a name that is cut at a space does not end in one`() {
        assertEquals("a".repeat(NAME_BYTES - 1), announcedName("a".repeat(NAME_BYTES - 1) + " and more"))
    }
}
