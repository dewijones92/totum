package com.dewijones92.totum.kids.mango

import com.dewijones92.totum.kids.Dot
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

class HeartTest {
    private val left = Dot(-1f, 0f)

    @Test
    fun `a right one is cheered, and then Mango does what it did before`() {
        val heart = Heart().feels(Happening.Shows(left), 1_000).feels(Happening.Right, 2_000)
        assertEquals(Mood.Cheers, heart.mood(2_500))
        assertEquals(Mood.Points(left), heart.mood(2_000 + Mood.Cheers.lastsMs))
    }

    @Test
    fun `something else makes Mango curious, however often it happens`() {
        val moods = (1..20).runningFold(Heart()) { heart, nth ->
            heart.feels(Happening.SomethingElse, nth * 500L)
        }.drop(1).mapIndexed { nth, heart -> heart.mood((nth + 1) * 500L) }
        assertEquals(setOf(Mood.Curious), moods.toSet())
    }

    @Test
    fun `left alone Mango juggles, yawns and sleeps`() {
        val heart = Heart().feels(Happening.Touched, 1_000)
        assertEquals(Mood.Rests, heart.mood(2_000))
        assertEquals(Mood.Juggles, heart.mood(1_000 + Heart.PLAYFUL_MS))
        assertEquals(Mood.Yawns, heart.mood(1_000 + Heart.SLEEPY_MS))
        assertEquals(Mood.Sleeps, heart.mood(1_000 + Heart.SLEEPY_MS + Mood.Yawns.lastsMs))
    }

    @Test
    fun `a touch wakes Mango, and what the game does by itself does not`() {
        val late = 5 * Heart.SLEEPY_MS
        val asleep = Heart()
        assertEquals(Mood.Sleeps, asleep.feels(Happening.Asked, late).mood(late))
        assertEquals(Mood.Surprised, asleep.feels(Happening.Touched, late).mood(late))
        assertEquals(Mood.Rests, asleep.feels(Happening.Touched, late).mood(late + Mood.Surprised.lastsMs))
    }

    @Test
    fun `the same tickle twice is not the same giggle`() {
        val once = Heart().feels(Happening.Tickle(Spot.BELLY), 100)
        val twice = once.feels(Happening.Tickle(Spot.BELLY), 200)
        assertNotEquals(once.mood(100), twice.mood(200))
    }

    @Test
    fun `it dances while the music plays`() {
        val dancing = Heart().feels(Happening.Music(beatMs = 500), 100)
        assertEquals(Mood.Dances(500), dancing.mood(20_000))
        assertEquals(Mood.Rests, dancing.feels(Happening.MusicEnds, 20_000).mood(20_001))
    }

    @Test
    fun `at bedtime Mango yawns once and sleeps, and what the games say does not wake it`() {
        val abed = Heart().feels(Happening.Touched, 500).feels(Happening.Bedtime, 1_000)
        val sleeps = 1_000 + Mood.Yawns.lastsMs
        assertEquals(Mood.Yawns, abed.mood(sleeps - 1))
        listOf(abed, abed.feels(Happening.Asked, sleeps), abed.feels(Happening.AskedAndDone, sleeps)).forEach { heart ->
            assertEquals(Mood.Sleeps, heart.mood(sleeps))
            assertEquals("it yawned again", Mood.Sleeps, heart.mood(500 + Heart.SLEEPY_MS + 1))
        }
    }

    @Test
    fun `a mood knows how long it has been there`() {
        val heart = Heart().feels(Happening.Right, 1_000)
        assertEquals(300L, heart.sinceMs(1_300))
        assertEquals(100L, Heart().feels(Happening.Touched, 1_000).sinceMs(1_100 + Heart.PLAYFUL_MS))
    }
}
