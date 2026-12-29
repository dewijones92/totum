package com.dewijones92.totum.karaoke

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class TrackMixTest {

    private val everyPart = shortArrayOf(1_000, 200, 400, 60)

    private fun mixed(input: ShortArray, start: TrackVolumes, wanted: TrackVolumes = start): ShortArray {
        val frames = input.size / FourTracks.CHANNELS
        return ShortArray(frames * 2).also { TrackMix(RATE, start).mix(input, frames, wanted, it) }
    }

    @Test
    fun `each part has its own volume, and the piano its two sides`() {
        assertArrayEquals(shortArrayOf(1_230, 1_430), mixed(everyPart, TrackVolumes(1f, 1f, 0.5f)))
        assertArrayEquals(shortArrayOf(200, 400), mixed(everyPart, TrackVolumes(0f, 1f, 0f)))
        assertArrayEquals(shortArrayOf(1_000, 1_000), mixed(everyPart, TrackVolumes(1f, 0f, 0f)))
        assertArrayEquals(shortArrayOf(60, 60), mixed(everyPart, TrackVolumes(0f, 0f, 1f)))
    }

    @Test
    fun `what is too loud stops at the edge and does not turn over`() {
        val loud = shortArrayOf(30_000, 30_000, -30_000, 30_000)

        assertArrayEquals(shortArrayOf(Short.MAX_VALUE, 30_000), mixed(loud, TrackVolumes(1f, 1f, 1f)))
    }

    @Test
    fun `a volume glides to its new value without a step`() {
        val steady = ShortArray(RATE / 10 * FourTracks.CHANNELS) { if (it % 4 == FourTracks.VOICE) 20_000 else 0 }

        val sides = mixed(steady, TrackVolumes(1f, 1f, 1f), TrackVolumes(0f, 1f, 1f))
        val left = sides.filterIndexed { i, _ -> i % 2 == 0 }

        val largest = left.zipWithNext { one, next -> abs(one - next) }.max()
        assertTrue("a step of $largest", largest < 20)
        assertEquals("silent within a tenth of a second", 0, left.last().toInt())
    }

    private companion object {
        const val RATE = 44_100
    }
}
