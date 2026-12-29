package com.dewijones92.totum.playback

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.CancellationException

class UntilFinishedTest {

    private var timeMs = 0L
    private var turns = 0

    /** Each turn takes 10 ms, as a decoder with nothing to give does. */
    private fun takeTurns(stillWanted: () -> Unit = {}, turn: (Int) -> Turn) =
        untilFinished(stillWanted, standsStillMs = 5_000, clock = { timeMs }) {
            timeMs += 10
            turn(++turns)
        }

    @Test
    fun `a decoder that stands still is given up`() {
        assertFalse(takeTurns { if (it <= 3) Turn.MOVED else Turn.NOTHING })
        assertEquals("three turns, and five seconds without any", 503, turns)
    }

    @Test
    fun `one that is slow but goes on is waited for`() {
        assertTrue(
            takeTurns {
                when {
                    it == 2_000 -> Turn.FINISHED
                    it % 499 == 0 -> Turn.MOVED
                    else -> Turn.NOTHING
                }
            },
        )
    }

    @Test
    fun `a cancel ends it at once`() {
        assertThrows(CancellationException::class.java) {
            takeTurns(stillWanted = { if (turns == 7) throw CancellationException() }) { Turn.NOTHING }
        }
        assertEquals(7, turns)
    }
}
