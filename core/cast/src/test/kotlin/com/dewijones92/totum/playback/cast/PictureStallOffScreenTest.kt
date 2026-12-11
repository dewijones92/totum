package com.dewijones92.totum.playback.cast

import com.dewijones92.totum.playback.cast.PictureStallJudge.Kind
import com.dewijones92.totum.playback.cast.PictureStallJudge.Verdict
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PictureStallOffScreenTest {

    private val judge = PictureStallJudge()

    private fun hiddenFor(
        seconds: Int,
        from: Long = 0,
        rendered: Int = 5_190,
        droppedPerSample: Int = 5,
    ): List<Verdict> =
        (0..seconds / 2).map { i ->
            judge.judge(phone(from + i * 2_000L, rendered, 100 + i * droppedPerSample, onScreen = false))
        }

    @Test
    fun `a picture with no surface is never stepped down however long the decoder drops frames behind it`() {
        val verdicts = hiddenFor(seconds = 120)

        assertEquals("kinds seen", setOf(Kind.NOT_WATCHING), verdicts.map { it.kind }.toSet())
        assertTrue("a step-down was asked for while nothing was on screen", verdicts.none { it.stepDown })
    }

    @Test
    fun `the report's shape, rendered stuck and drops climbing for minutes with no surface, asks for nothing`() {
        val verdicts = (0..30).map { i ->
            judge.judge(
                phone(i * 2_000L, rendered = 5_190, dropped = 589 + i * 14, skipped = 4_064 + i * 37, onScreen = false)
            )
        }

        assertEquals(0, verdicts.count { it.stepDown })
        assertEquals(0, verdicts.count { it.decoder })
    }

    @Test
    fun `buffering with plenty loaded is not the decoder starving while no surface is attached`() {
        val verdicts = (0..20).map { i ->
            judge.judge(
                phone(
                    i * 2_000L,
                    rendered = 5_190,
                    dropped = 100 + i,
                    buffering = true,
                    playing = false,
                    ahead = 56_000,
                    onScreen = false
                ),
            )
        }

        assertEquals(setOf(Kind.NOT_WATCHING), verdicts.map { it.kind }.toSet())
        assertTrue(verdicts.none { it.stepDown })
    }

    @Test
    fun `leaving the screen mid window resets it, and says the picture was off screen`() {
        (0..2).forEach { judge.judge(phone(it * 2_000L, 5_190, 100 + it)) }
        val left = judge.judge(phone(6_000, 5_190, 110, onScreen = false))

        assertEquals(Kind.NOT_WATCHING, left.kind)
        assertNotNull(left.windowNote)
        assertTrue(left.windowNote!!, left.windowNote!!.startsWith("window reset: no picture is on screen"))
        assertTrue(left.why, left.why.contains("onScreen=false"))
    }

    @Test
    fun `when the picture comes back the ten seconds start again from that sample`() {
        hiddenFor(seconds = 60)
        val back = (0..4).map { i ->
            judge.judge(
                phone(70_000L + i * 2_000L, rendered = 5_190, dropped = 1_000 + i * 5)
            )
        }
        val stillWaiting = judge.judge(phone(78_000, rendered = 5_190, dropped = 1_040))
        val due = judge.judge(phone(80_000, rendered = 5_190, dropped = 1_050))

        assertEquals(Kind.WAITING, back.first().kind)
        assertEquals("the hidden minute must not count toward the window", 0L, back.first().idleMs)
        assertTrue(back.none { it.stepDown })
        assertFalse(stillWaiting.stepDown)
        assertEquals(Kind.STEP_DOWN, due.kind)
        assertEquals(10_000L, due.idleMs)
    }

    @Test
    fun `drops counted while the picture was off screen do not make a healthy picture a slideshow when it returns`() {
        hiddenFor(seconds = 60, rendered = 100, droppedPerSample = 200)
        var rendered = 100
        val verdicts = (0..10).map { i ->
            rendered += 40
            judge.judge(phone(70_000L + i * 2_000L, rendered = rendered, dropped = 12_100 + i))
        }

        assertTrue(verdicts.none { it.stepDown })
        assertTrue(verdicts.drop(1).all { it.kind == Kind.MOVING })
    }

    @Test
    fun `a device sample carries no surface and is judged as before`() {
        val sample = PictureStallJudge.Sample(atMs = 0, playing = true, buffering = false, positionMs = 5_000)
        assertTrue(sample.onScreen)

        val deckJudge = PictureStallJudge()
        deckJudge.judge(pi(0, 5_000))
        val frozen = deckJudge.judge(pi(10_000, 5_000))

        assertEquals(Kind.STEP_DOWN, frozen.kind)
    }
}
