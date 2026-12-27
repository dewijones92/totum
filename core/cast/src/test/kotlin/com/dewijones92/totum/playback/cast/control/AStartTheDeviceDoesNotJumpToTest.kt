package com.dewijones92.totum.playback.cast.control

import org.junit.Assert.assertEquals
import org.junit.Test

class AStartTheDeviceDoesNotJumpToTest {

    private var clockMs = 0L
    private var state = RendererState.PLAYING
    private var tellsItsPlace = true
    private var moves = true
    private var placeMs = 0L
    private var swallows = 0
    private val jumps = mutableListOf<Long>()
    private val missed = mutableListOf<Long>()
    private val watch = RendererWatch(
        "TV",
        clock = { clockMs },
        pollMs = 1_000,
        polls = false,
        look = { RendererSnapshot(state, placeMs, durationMs = 3_600_000, tellsItsPlace = tellsItsPlace) },
        seekNow = ::jump,
    ).also { it.onStartMissed = { wantedMs -> missed += wantedMs } }

    private fun jump(toMs: Long) {
        jumps += toMs
        if (swallows > 0) swallows-- else placeMs = toMs
    }

    private fun starts(fromMs: Long, swallowed: Int, atMs: Long = 0) {
        swallows = swallowed
        placeMs = atMs
        watch.beforeLoad()
        watch.loaded(fromMs)
    }

    private fun goesOn(seconds: Int) = repeat(seconds) {
        watch.poll()
        clockMs += 1_000
        if (moves && state == RendererState.PLAYING) placeMs += 1_000
    }

    @Test
    fun `a start that was swallowed is asked for again, and once the device is there no more`() {
        starts(FIVE_MINUTES, swallowed = 1)

        goesOn(seconds = 60)

        assertEquals(listOf(FIVE_MINUTES, FIVE_MINUTES), jumps)
        assertEquals(emptyList<Long>(), missed)
    }

    @Test
    fun `a start that is swallowed every time is asked for three times, and that is told once`() {
        starts(FIVE_MINUTES, swallowed = 9)

        goesOn(seconds = 60)

        assertEquals(listOf(FIVE_MINUTES, FIVE_MINUTES, FIVE_MINUTES), jumps)
        assertEquals(listOf(FIVE_MINUTES), missed)
    }

    @Test
    fun `a device that went there is asked once, also when it lands on a picture some seconds early`() {
        starts(FIVE_MINUTES, swallowed = 0)
        goesOn(seconds = 1)
        placeMs = FIVE_MINUTES - 9_000

        goesOn(seconds = 60)

        assertEquals(listOf(FIVE_MINUTES), jumps)
    }

    @Test
    fun `half of a long jump is not there, and neither is a place near the wanted one that it did not jump to`() {
        starts(FIVE_MINUTES, swallowed = 0)
        goesOn(seconds = 1)
        placeMs = FIVE_MINUTES * 2 / 3
        goesOn(seconds = 20)
        assertEquals(listOf(FIVE_MINUTES, FIVE_MINUTES), jumps)

        jumps.clear()
        starts(14_000, swallowed = 1)
        goesOn(seconds = 20)

        assertEquals(listOf(14_000L, 14_000L), jumps)
    }

    @Test
    fun `a device that is after the place is left alone`() {
        starts(FIVE_MINUTES, swallowed = 9, atMs = 2 * FIVE_MINUTES)

        goesOn(seconds = 60)

        assertEquals(listOf(FIVE_MINUTES), jumps)
        assertEquals(emptyList<Long>(), missed)
    }

    @Test
    fun `a device that says 0 all the time, or no place at all, is asked once`() {
        moves = false
        starts(FIVE_MINUTES, swallowed = 9)
        goesOn(seconds = 60)
        assertEquals(listOf(FIVE_MINUTES), jumps)

        jumps.clear()
        moves = true
        tellsItsPlace = false
        starts(FIVE_MINUTES, swallowed = 9)
        goesOn(seconds = 60)

        assertEquals(listOf(FIVE_MINUTES), jumps)
        assertEquals(emptyList<Long>(), missed)
    }

    @Test
    fun `our own guess of the place is no word of the device`() {
        moves = false
        starts(FIVE_MINUTES, swallowed = 9)
        goesOn(seconds = 1)

        watch.moved(20_000)
        goesOn(seconds = 30)

        assertEquals(listOf(FIVE_MINUTES), jumps)
    }

    @Test
    fun `time spent loading or paused does not count`() {
        starts(FIVE_MINUTES, swallowed = 9)
        goesOn(seconds = 2)
        state = RendererState.OTHER
        goesOn(seconds = 30)
        state = RendererState.PAUSED
        goesOn(seconds = 30)
        assertEquals(listOf(FIVE_MINUTES), jumps)

        state = RendererState.PLAYING
        goesOn(seconds = 3)

        assertEquals(listOf(FIVE_MINUTES, FIVE_MINUTES), jumps)
    }

    @Test
    fun `a jump the person makes wins, and is not made a second time`() {
        starts(FIVE_MINUTES, swallowed = 9)
        goesOn(seconds = 2)

        watch.seek(60_000)
        goesOn(seconds = 60)

        assertEquals(listOf(FIVE_MINUTES, 60_000L), jumps)
        assertEquals(emptyList<Long>(), missed)
    }

    @Test
    fun `the next item and a stop end it`() {
        starts(FIVE_MINUTES, swallowed = 9)
        goesOn(seconds = 2)
        starts(0, swallowed = 9)
        goesOn(seconds = 30)
        assertEquals(listOf(FIVE_MINUTES), jumps)

        starts(FIVE_MINUTES, swallowed = 9)
        goesOn(seconds = 2)
        watch.stopped()
        goesOn(seconds = 30)

        assertEquals(listOf(FIVE_MINUTES, FIVE_MINUTES), jumps)
    }

    @Test
    fun `the words say which device and which place`() {
        val words = listOf(12_000L, 300_000L, 900_000L, 3_723_000L).map { startedFromTheBeginning("Kitchen", it) }

        assertEquals(listOf("0:12", "5:00", "15:00", "1:02:03"), words.map { it.substringAfterLast(' ') })
        assertEquals("⚠️ Kitchen started this from the beginning, it did not go to 5:00", words[1])
    }

    private companion object {
        const val FIVE_MINUTES = 300_000L
    }
}
