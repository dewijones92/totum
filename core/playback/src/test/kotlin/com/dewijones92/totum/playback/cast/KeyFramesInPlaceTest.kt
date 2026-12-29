package com.dewijones92.totum.playback.cast

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Twenty seconds go through a stand-in for the encoder, 25 pictures a second. */
class KeyFramesInPlaceTest {

    @Test
    fun `however many pictures an encoder keeps back, each piece begins with a key frame`() {
        listOf(0, 1, 3).forEach { keepsBack ->
            val encoder = StandIn(keepsBack).also(StandIn::runs)

            assertEquals("$keepsBack kept back", listOf(0L, 4_000, 8_000, 12_000, 16_000), encoder.piecesBeginAtMs)
        }
    }

    @Test
    fun `a key frame that goes to a picture still inside is asked for again at once`() {
        listOf(0, 1, 3).forEach { keepsBack ->
            val encoder = StandIn(keepsBack, takesTheWishTo = Wish.THE_NEXT_ONE_OUT).also(StandIn::runs)

            encoder.isLateAtMostBy(pictures = keepsBack + 1)
        }
    }

    @Test
    fun `an encoder that passes over the first request is asked again at once`() {
        listOf(0, 1, 3).forEach { keepsBack ->
            val encoder = StandIn(keepsBack, passesOver = setOf(1)).also(StandIn::runs)

            encoder.isLateAtMostBy(pictures = keepsBack + 1)
            assertEquals("only the second piece is late", 4, encoder.piecesBeginAtMs.count { it % 4_000 == 0L })
            assertEquals("one more than the five pieces", 6, encoder.asked)
        }
    }

    @Test
    fun `it waits once for an encoder that keeps pictures back`() {
        val encoder = StandIn(keepsBack = 3).also(StandIn::runs)

        assertEquals("${encoder.keys}", 500L, encoder.keys.waitedMs)
    }

    @Test
    fun `it waits for an encoder that stands still for a while, each time`() {
        val encoder = StandIn(standsStillAtMs = mapOf(3_880L to 200L, 11_880L to 300L)).also(StandIn::runs)

        assertEquals(listOf(0L, 4_000, 8_000, 12_000, 16_000), encoder.piecesBeginAtMs)
        assertEquals("${encoder.keys}", 80L + 180L, encoder.keys.waitedMs)
    }

    @Test
    fun `an encoder that stood still for too long is waited for again the next time`() {
        val encoder = StandIn(
            takesTheWishTo = Wish.THE_NEXT_ONE_OUT,
            standsStillAtMs = mapOf(3_880L to 1_000L, 11_880L to 300L),
        ).also(StandIn::runs)

        assertEquals(listOf(0L, 4_400, 8_000, 12_000, 16_000), encoder.piecesBeginAtMs)
        assertEquals("${encoder.keys}", 500L + 180L, encoder.keys.waitedMs)
    }

    private fun StandIn.isLateAtMostBy(pictures: Int) {
        val late = piecesBeginAtMs.mapIndexed { piece, atMs -> atMs - piece * 4_000 }
        assertEquals("$late", 5, late.size)
        assertTrue("$late", late.all { it in 0L..pictures * 40L })
    }

    private enum class Wish { THE_NEXT_ONE_IN, THE_NEXT_ONE_OUT }

    /** A picture goes in every 40 ms. [passesOver] counts the requests from 0. */
    private class StandIn(
        private val keepsBack: Int = 0,
        private val takesTheWishTo: Wish = Wish.THE_NEXT_ONE_IN,
        private val passesOver: Set<Int> = emptySet(),
        private val standsStillAtMs: Map<Long, Long> = emptyMap(),
    ) {
        private class Picture(val atMs: Long, var isKey: Boolean)

        private val inside = ArrayDeque<Picture>()
        private var clockMs = 0L
        private var stillUntilMs = 0L
        private var isWished = true
        var asked = 0
            private set
        val piecesBeginAtMs = mutableListOf<Long>()
        val keys = KeyFramesInPlace(
            nextKeyUs = { piecesBeginAtMs.size * 4_000_000L },
            drain = ::drain,
            ask = { if (asked++ !in passesOver) isWished = true },
            nanoTime = { clockMs * 1_000_000 },
            pause = { clockMs++ },
        )

        fun runs() = (0L until 20_000L step 40).forEach { atMs ->
            keys.before(atMs * 1_000)
            standsStillAtMs[atMs]?.let { stillUntilMs = clockMs + it }
            inside += Picture(atMs, isKey = takesTheWishTo == Wish.THE_NEXT_ONE_IN && isWished)
            if (takesTheWishTo == Wish.THE_NEXT_ONE_IN) isWished = false
            keys.wentIn()
            clockMs += 40
        }

        private fun drain(): Int {
            if (clockMs < stillUntilMs) return 0
            var out = 0
            while (inside.size > keepsBack) {
                val picture = inside.removeFirst()
                if (takesTheWishTo == Wish.THE_NEXT_ONE_OUT && isWished) {
                    picture.isKey = true
                    isWished = false
                }
                val startsAPiece = picture.isKey && picture.atMs >= piecesBeginAtMs.size * 4_000L
                if (startsAPiece) piecesBeginAtMs += picture.atMs
                keys.cameOut(picture.atMs * 1_000, picture.isKey)
                out++
            }
            return out
        }
    }
}
