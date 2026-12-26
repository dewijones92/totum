package com.dewijones92.totum.playback.cast

import org.junit.Assert.assertEquals
import org.junit.Test

class KeptStreamsTest {

    private val kept = KeptStreams(most = 3)

    private fun open(vararg tokens: String): List<String> = tokens.flatMap { kept.opened(it) }

    @Test
    fun `the one played from stays, however many are opened after it`() {
        open("playing")
        kept.askedFor("playing")

        assertEquals(listOf("a", "b", "c"), open("a", "b", "c", "d", "e"))
    }

    @Test
    fun `it stays too when the TV has already looked at the next one`() {
        open("playing", "next")
        kept.askedFor("playing")
        kept.askedFor("next")

        assertEquals(listOf("a", "b", "c"), open("a", "b", "c", "d"))
    }

    @Test
    fun `one just handed over and not asked for yet goes after those that were played before it`() {
        val roomier = KeptStreams(most = 4)
        listOf("first", "second", "third", "fourth").forEach { roomier.opened(it) }
        listOf("first", "second", "third", "fourth").forEach(roomier::askedFor)

        assertEquals(listOf("first"), roomier.opened("short"))
        assertEquals(listOf("second"), roomier.opened("next"))
    }

    @Test
    fun `one let go of makes room itself`() {
        open("a", "b", "c")
        kept.gone("b")

        assertEquals(emptyList<String>(), open("d"))
        assertEquals(listOf("a"), open("e"))
    }
}
