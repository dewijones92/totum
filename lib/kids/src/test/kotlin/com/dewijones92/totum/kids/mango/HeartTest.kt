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
    fun `at bedtime Mango yawns once and sleeps, and neither the games nor a touch wake it`() {
        val abed = Heart().feels(Happening.Touched, 500).feels(Happening.Bedtime, 1_000)
        val sleeps = 1_000 + Mood.Yawns.lastsMs
        assertEquals(Mood.Yawns, abed.mood(sleeps - 1))
        val later = listOf(Happening.Asked, Happening.AskedAndDone, Happening.Touched).map { abed.feels(it, sleeps) }
        (later + abed).forEach { heart ->
            assertEquals(Mood.Sleeps, heart.mood(sleeps))
            assertEquals("it yawned again", Mood.Sleeps, heart.mood(500 + Heart.SLEEPY_MS + 1))
        }
    }

    @Test
    fun `it dances on while the child only watches, but music does not wake it`() {
        val asleep = Heart.SLEEPY_MS + Mood.Yawns.lastsMs
        val music = Happening.Music(beatMs = 500)
        val watched = Heart().feels(Happening.Touched, 1_000)
        assertEquals(Mood.Sleeps, watched.mood(1_000 + asleep))
        assertEquals(Mood.Dances(500), watched.feels(music, 2_000).mood(1_000 + 5 * asleep))
        val nobodyThere = watched.feels(music, 1_000 + asleep)
        assertEquals(Mood.Sleeps, nobodyThere.mood(1_000 + asleep))
        val touched = nobodyThere.feels(Happening.Touched, 2 * asleep)
        assertEquals(Mood.Dances(500), touched.mood(2 * asleep + Mood.Surprised.lastsMs))
    }

    @Test
    fun `words that are said while it dances do not stop the dance`() {
        val dancing = Heart().feels(Happening.Music(beatMs = 500), 1_000)
        val said = listOf(Happening.Asked, Happening.AskedAndDone, Happening.Shows(left))
        assertEquals(Mood.Listens, Heart().feels(Happening.Asked, 2_000).mood(2_000))
        val moods = said.runningFold(dancing) { heart, what -> heart.feels(what, 2_000) }.map { it.mood(2_000) }
        assertEquals(setOf(Mood.Dances(500)), moods.toSet())
    }

    @Test
    fun `it points until that was enough, and nothing else ends with it`() {
        val points = Heart().feels(Happening.Shows(left), 1_000)
        assertEquals(Mood.Points(left), points.mood(2_000))
        assertEquals(Mood.Rests, points.feels(Happening.ShownEnough, 2_000).mood(2_000))
        val listens = Heart().feels(Happening.Asked, 1_000)
        assertEquals(Mood.Listens, listens.feels(Happening.ShownEnough, 2_000).mood(2_000))
    }

    @Test
    fun `a thing in its place is cheered, but it does not keep Mango awake and does not wake it`() {
        val touched = Heart().feels(Happening.Touched, 1_000)
        val late = 1_000 + Heart.SLEEPY_MS + Mood.Yawns.lastsMs
        val placed = touched.feels(Happening.InPlace, late - 10_000)
        assertEquals(Mood.Cheers, placed.mood(late - 10_000))
        assertEquals(Mood.Sleeps, placed.mood(late))
        assertEquals(Mood.Sleeps, placed.feels(Happening.InPlace, late).mood(late))
    }

    @Test
    fun `the end of a stop makes it slide, but it does not keep Mango awake and does not wake it`() {
        val touched = Heart().feels(Happening.Touched, 1_000)
        val late = 1_000 + Heart.SLEEPY_MS + Mood.Yawns.lastsMs
        val done = touched.feels(Happening.StopDone, late - 10_000)
        assertEquals(Mood.Slides, done.mood(late - 10_000))
        assertEquals(Mood.Sleeps, done.mood(late))
        assertEquals(Mood.Sleeps, done.feels(Happening.StopDone, late).mood(late))
    }

    @Test
    fun `a mood knows how long it has been there`() {
        val heart = Heart().feels(Happening.Right, 1_000)
        assertEquals(300L, heart.sinceMs(1_300))
        assertEquals(100L, Heart().feels(Happening.Touched, 1_000).sinceMs(1_100 + Heart.PLAYFUL_MS))
    }
}
