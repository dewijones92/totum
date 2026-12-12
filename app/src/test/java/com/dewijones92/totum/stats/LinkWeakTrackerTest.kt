package com.dewijones92.totum.stats

import com.dewijones92.totum.data.network.LinkQuality
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LinkWeakTrackerTest {

    private val minute = 60_000L
    private var mono = 0L
    private var wall = 1_700_000_000_000L
    private val recorded = mutableListOf<StatEvent.LinkWeak>()
    private val tracker = LinkWeakTracker({ recorded += it }, { wall }, { mono })

    private fun after(ms: Long, quality: LinkQuality) {
        mono += ms
        wall += ms
        tracker.observe(quality)
    }

    @Test
    fun `a weak span is recorded when the link recovers, dated from when it went weak`() {
        after(0, LinkQuality.GOOD)
        val wentWeak = wall + minute
        after(minute, LinkQuality.WEAK)
        after(4 * minute, LinkQuality.GOOD)

        assertEquals(listOf(StatEvent.LinkWeak(wentWeak, 4 * minute)), recorded)
    }

    @Test
    fun `an offline link is not weak time`() {
        after(0, LinkQuality.GOOD)
        after(minute, LinkQuality.NONE)
        after(minute, LinkQuality.GOOD)

        assertTrue(recorded.isEmpty())
    }

    @Test
    fun `a weak link that goes offline ends the span`() {
        after(0, LinkQuality.WEAK)
        after(2 * minute, LinkQuality.NONE)

        assertEquals(2 * minute, recorded.single().durationMs)
    }

    @Test
    fun `a long weak spell is saved in parts and the rest when it ends`() {
        after(0, LinkQuality.WEAK)
        repeat(11) { after(minute, LinkQuality.WEAK) }
        assertEquals(listOf(10 * minute), recorded.map { it.durationMs })

        after(minute, LinkQuality.GOOD)
        assertEquals(listOf(10 * minute, 2 * minute), recorded.map { it.durationMs })
    }

    @Test
    fun `repeated weak readings do not start a second span`() {
        after(0, LinkQuality.WEAK)
        after(minute, LinkQuality.WEAK)
        after(minute, LinkQuality.GOOD)

        assertEquals(1, recorded.size)
        assertEquals(2 * minute, recorded.single().durationMs)
    }
}
