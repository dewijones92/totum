package com.dewijones92.totum.kids.mango

import com.dewijones92.totum.kids.Dot
import com.dewijones92.totum.kids.Loudness
import com.dewijones92.totum.kids.OwnTake
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class SqueakTest {
    private val heard = listOf(Mood.Cheers, Mood.Surprised, Mood.Curious, Mood.Yawns, Mood.Slides) +
        (0..4).map { Mood.Tickled(Spot.BELLY, it) }

    @Test
    fun `every squeak is short, quieter than the words, and begins and ends in silence`() {
        heard.forEach { mood ->
            val sound = checkNotNull(Squeak.of(mood))
            assertTrue("$mood", sound.size <= OwnTake.RATE * 13 / 10)
            val loud = Loudness.of(sound.map { it / 32_768.0 }.toDoubleArray())
            assertTrue("$mood at $loud", loud < Loudness.OF_THE_CLIPS - 5.5)
            assertTrue("$mood", abs(sound.first().toInt()) < 200 && abs(sound.last().toInt()) < 200)
        }
    }

    @Test
    fun `five giggles in a row are five different ones`() {
        val giggles = heard.filterIsInstance<Mood.Tickled>().map { checkNotNull(Squeak.of(it)).toList() }
        assertEquals(giggles.size, giggles.toSet().size)
    }

    @Test
    fun `Mango is quiet while a word is said, while it waits and in its sleep`() {
        val quiet = listOf(
            Mood.Rests,
            Mood.Listens,
            Mood.Thinks,
            Mood.Points(Dot(0f, 0f)),
            Mood.Dances(500),
            Mood.Juggles,
            Mood.Sleeps,
        )
        quiet.forEach { assertNull("$it", Squeak.of(it)) }
    }
}
