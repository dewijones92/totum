package com.dewijones92.totum.playback.cast

import com.dewijones92.totum.domain.LinkRung
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ScreenPictureJudgeTest {

    private var clock = 1_000_000L
    private val notes = mutableListOf<String>()
    private val judge = ScreenPictureJudge({ clock }) { notes += it }
    private var position = 0L
    private var height = 1080
    private var load = 1L

    private val ladder = listOf(LinkRung(1080, 4_000), LinkRung(720, 2_500), LinkRung(480, 1_200), LinkRung(360, 700))

    private fun second(
        aheadMs: Long = 60_000,
        kbps: Int? = 20_000,
        buffering: Boolean = false,
        playing: Boolean = true,
        stuck: Boolean = false,
        rest: Boolean = false,
        offered: List<LinkRung> = ladder,
    ): ScreenStep? {
        clock += 1_000
        if (playing && !buffering && !stuck) position += 1_000
        return judge.heard(
            ScreenFlow(load, position, playing, buffering, aheadMs, 60_000, rest, kbps, height, offered, stuck),
        )?.also { height = it.to.rung.height }
    }

    private fun seconds(count: Int, step: () -> ScreenStep?): ScreenStep? =
        (1..count).firstNotNullOfOrNull { step() }

    @Test
    fun `a good link is left at its best picture for as long as it plays`() {
        assertNull(seconds(600) { second() })
    }

    @Test
    fun `one stall on a link that does not carry the picture steps down to the one it does`() {
        seconds(10) { second(aheadMs = 20_000, kbps = 1_700) }

        val step = second(aheadMs = 0, kbps = 1_700, buffering = true)

        assertEquals(480, step?.to?.rung?.height)
        assertEquals(false, step?.up)
    }

    @Test
    fun `one stall on a link that carries the picture is only counted, a second steps down`() {
        seconds(10) { second() }
        assertNull(second(aheadMs = 0, buffering = true))
        seconds(20) { second() }

        assertEquals(720, second(aheadMs = 0, buffering = true)?.to?.rung?.height)
    }

    @Test
    fun `a wait that does not end steps down though nothing was measured`() {
        seconds(10) { second(kbps = null) }

        assertEquals(720, seconds(14) { second(aheadMs = 0, kbps = null, buffering = true) }?.to?.rung?.height)
    }

    @Test
    fun `a buffer that runs dry steps down before it stalls`() {
        seconds(5) { second(aheadMs = 30_000, kbps = 3_000) }
        var ahead = 13_000L

        val step = seconds(12) { second(aheadMs = ahead, kbps = 3_000).also { ahead -= 700 } }

        assertEquals(480, step?.to?.rung?.height)
        assertTrue(step!!.why, step.why.contains("runs dry"))
    }

    @Test
    fun `a buffer that empties because the film ends is no reason`() {
        var ahead = 13_000L
        assertNull(seconds(12) { second(aheadMs = ahead, kbps = 1_000, rest = true).also { ahead -= 1_000 } })
    }

    @Test
    fun `waiting at the start and after a jump is not a stall`() {
        assertNull(seconds(30) { second(aheadMs = 0, kbps = 500, buffering = true, offered = emptyList()) })
        load = 2
        assertNull(seconds(8) { second(aheadMs = 0, buffering = true) })
        seconds(10) { second() }
        position += 600_000

        assertNull(seconds(3) { second(aheadMs = 0, buffering = true) })
    }

    @Test
    fun `a paused page and one that stands still with media in hand never lose the picture`() {
        seconds(10) { second() }

        assertNull(seconds(300) { second(playing = false, kbps = 300) })
        assertNull(seconds(300) { second(stuck = true, kbps = 300) })
    }

    @Test
    fun `at the lowest picture it says so once and keeps going`() {
        height = 360
        seconds(10) { second(kbps = 200) }
        assertNull(seconds(40) { second(aheadMs = 0, kbps = 200, buffering = true) })
        assertEquals(1, notes.count { it.contains("no lower picture") })
    }

    @Test
    fun `it goes back up only after a calm minute, a full buffer and a link that carries more`() {
        seconds(10) { second(kbps = 1_700) }
        assertNotNull(second(aheadMs = 0, kbps = 1_700, buffering = true))

        assertNull("too soon", seconds(55) { second(kbps = 20_000) })
        assertNull("not full", seconds(60) { second(aheadMs = 20_000, kbps = 20_000) })
        assertNull("no faster", seconds(60) { second(kbps = 1_700) })
        assertEquals(1080, second(kbps = 20_000)?.to?.rung?.height)
    }

    @Test
    fun `going up too soon makes the next try wait twice as long`() {
        seconds(10) { second(kbps = 1_700) }
        second(aheadMs = 0, kbps = 1_700, buffering = true)
        assertEquals(true, seconds(70) { second(kbps = 20_000) }?.up)
        seconds(20) { second(kbps = 20_000) }
        assertEquals(false, second(aheadMs = 0, kbps = 1_700, buffering = true)?.up)

        assertNull(seconds(110) { second(kbps = 20_000) })
        assertEquals(true, seconds(15) { second(kbps = 20_000) }?.up)
    }

    @Test
    fun `a step is not asked again while the page is still taking it`() {
        seconds(10) { second(kbps = 1_700) }
        second(aheadMs = 0, kbps = 1_700, buffering = true)
        height = 1080

        assertNull(seconds(8) { second(aheadMs = 0, kbps = 1_700, buffering = true) })
    }
}
