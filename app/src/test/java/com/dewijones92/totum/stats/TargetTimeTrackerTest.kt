package com.dewijones92.totum.stats

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TargetTimeTrackerTest {

    private val minute = 60_000L
    private var mono = 0L
    private var wall = 1_700_000_000_000L
    private val recorded = mutableListOf<StatEvent.TargetTime>()
    private val tracker = TargetTimeTracker({ recorded += it }, { wall }, { mono })

    private val tv = TargetSight("lg", "Living room TV", "TV")
    private val cast = TargetSight("cc", "Bedroom Chromecast", "CHROMECAST")

    private fun after(ms: Long, vararg playing: TargetSight) {
        mono += ms
        wall += ms
        tracker.observe(playing.toSet())
    }

    @Test
    fun `a run that ends is recorded with the minutes it was seen playing`() {
        after(0, tv)
        after(minute, tv)
        after(minute, tv)
        after(minute)

        assertEquals(listOf(3 * minute), recorded.map { it.playedMs })
        assertEquals("Living room TV", recorded.single().target)
        assertEquals("TV", recorded.single().targetKind)
    }

    @Test
    fun `two targets playing at once are counted separately`() {
        after(0, tv, cast)
        repeat(5) { after(minute, tv, cast) }
        repeat(5) { after(minute, tv) }
        after(minute)

        assertEquals(
            mapOf("Living room TV" to 11 * minute, "Bedroom Chromecast" to 6 * minute),
            recorded.groupBy({ it.target }, { it.playedMs }).mapValues { it.value.sum() },
        )
    }

    @Test
    fun `a long run is saved in parts so little is lost if the app dies`() {
        after(0, tv)
        repeat(12) { after(minute, tv) }

        assertEquals(listOf(10 * minute), recorded.map { it.playedMs })
        after(minute)
        assertEquals(listOf(10 * minute, 3 * minute), recorded.map { it.playedMs })
    }

    @Test
    fun `a gap with nothing seen is not counted as play`() {
        after(0, tv)
        after(minute, tv)
        after(3 * 60 * minute, tv)
        after(minute)

        assertEquals(listOf(minute, minute), recorded.map { it.playedMs })
    }

    @Test
    fun `nothing playing records nothing`() {
        after(0)
        after(minute)

        assertTrue(recorded.isEmpty())
    }
}
