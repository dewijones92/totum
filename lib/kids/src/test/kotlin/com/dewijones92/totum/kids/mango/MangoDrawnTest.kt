package com.dewijones92.totum.kids.mango

import com.dewijones92.totum.kids.Dot
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

class MangoDrawnTest {
    private val left = Dot(-1f, 0.2f)
    private val right = Dot(1f, 0.2f)
    private val asleepMs = Heart.SLEEPY_MS + Mood.Yawns.lastsMs + SETTLED_MS
    private val told: Map<Mood, List<Happening>> = mapOf<Mood, List<Happening>>(
        Mood.Rests to listOf(Happening.Touched),
        Mood.Listens to listOf(Happening.Asked),
        Mood.Thinks to listOf(Happening.AskedAndDone),
        Mood.Points(left) to listOf(Happening.Shows(left)),
        Mood.Points(right) to listOf(Happening.Shows(right)),
        Mood.Dances(BEAT_MS) to listOf(Happening.Music(BEAT_MS)),
        Mood.Cheers to listOf(Happening.Right),
        Mood.Curious to listOf(Happening.SomethingElse),
        Mood.Slides to listOf(Happening.StopDone),
    ) + Spot.entries.associate { Mood.Tickled(it, 0) to listOf(Happening.Tickle(it)) }

    private fun Mango.plays(ms: Long): Mango = apply { for (now in 0L..ms step A_PICTURE_MS) moves(now) }

    private fun Mango.drawn(nowMs: Long, worn: Set<Treasure> = emptySet(), tiny: Boolean = false): List<Stroke> =
        KeepsWhatItDraws().also { draw(it, nowMs, Wardrobe(box = worn, worn = worn), tiny) }.strokes

    private fun List<Stroke>.white(): Int = count { it.paint == Paint.WHITE && it.alpha == 1f }

    private fun pictures(): Map<Mood, List<Stroke>> {
        val byWhatHappens = told.map { (mood, happens) ->
            val mango = Mango().apply { happens.forEach { feels(it, 0) } }.plays(SETTLED_MS)
            assertEquals(mood, mango.mood(SETTLED_MS))
            mood to mango.drawn(SETTLED_MS)
        }
        val byItself = mapOf(
            Mood.Juggles to Heart.PLAYFUL_MS + SETTLED_MS,
            Mood.Yawns to Heart.SLEEPY_MS + SETTLED_MS,
            Mood.Sleeps to asleepMs,
        ).map { (mood, late) ->
            val mango = Mango().plays(late)
            assertEquals(mood, mango.mood(late))
            mood to mango.drawn(late)
        }
        val woken = Mango().plays(asleepMs).apply { feels(Happening.Touched, asleepMs) }
        assertEquals(Mood.Surprised, woken.mood(asleepMs + SETTLED_MS))
        for (now in asleepMs..asleepMs + SETTLED_MS step A_PICTURE_MS) woken.moves(now)
        return (byWhatHappens + byItself).toMap() + (Mood.Surprised to woken.drawn(asleepMs + SETTLED_MS))
    }

    @Test
    fun `every mood is a picture of its own, and nothing of it flies away`() {
        val pictures = pictures()
        assertEquals(told.size + 4, pictures.size)
        assertEquals("two moods look the same", pictures.size, pictures.values.toSet().size)
        pictures.forEach { (mood, picture) ->
            val far = picture.flatMap(Stroke::ends).filterNot { it.x in -FAR..FAR && it.y in -FAR_UP..FAR_DOWN }
            assertTrue("$mood draws at $far", far.isEmpty())
        }
    }

    @Test
    fun `only while it juggles there is a pebble`() {
        pictures().forEach { (mood, picture) ->
            assertEquals("$mood", mood == Mood.Juggles, picture.any { it.paint == Paint.PEBBLE })
        }
    }

    @Test
    fun `eyes that are shut have no white in them, and open ones have`() {
        val shut = setOf(Mood.Sleeps, Mood.Yawns, Mood.Cheers)
        val open = setOf(Mood.Listens, Mood.Curious, Mood.Points(left), Mood.Surprised)
        val whites = pictures().mapValues { (_, picture) -> picture.white() }
        shut.forEach { assertTrue("$it: ${whites[it]}", whites.getValue(it) <= TEETH) }
        open.forEach { assertTrue("$it: ${whites[it]}", whites.getValue(it) >= WHITES_OF_TWO_EYES) }
    }

    @Test
    fun `each of the eight things is drawn, alone and on Mango, and adds to the picture`() {
        val mango = Mango(still = true).plays(A_PICTURE_MS)
        val bare = mango.drawn(A_PICTURE_MS)
        assertEquals("a picture is not the same twice", bare, mango.drawn(A_PICTURE_MS))
        val alone = Treasure.entries.map { thing -> KeepsWhatItDraws().also(thing::draw).strokes }
        assertEquals("two things look the same", Treasure.entries.size, alone.toSet().size)
        Treasure.entries.zip(alone).forEach { (thing, itself) ->
            val dressed = mango.drawn(A_PICTURE_MS, setOf(thing))
            assertTrue("$thing draws nothing", itself.isNotEmpty())
            assertEquals("$thing on Mango", itself.map(Stroke::paint), (dressed - bare.toSet()).map(Stroke::paint))
            val hidden = listOf(Paint.HONEY).filter { thing.coversTheTuft }
            assertEquals("$thing hides more than the tuft", hidden, (bare - dressed.toSet()).map(Stroke::paint))
            val outside = dressed.flatMap(Stroke::ends).filterNot { it.x in WIDE && it.y in HIGH }
            assertTrue("$thing is outside the frame at $outside", outside.isEmpty())
        }
    }

    @Test
    fun `it lies down without its guitar, and has it again when it stands`() {
        val guitar = setOf(Treasure.TINY_GUITAR)
        val stands = Mango().plays(SETTLED_MS)
        assertNotEquals(stands.drawn(SETTLED_MS), stands.drawn(SETTLED_MS, guitar))
        val sleeps = Mango().plays(asleepMs)
        assertEquals(sleeps.drawn(asleepMs), sleeps.drawn(asleepMs, guitar))
    }

    @Test
    fun `small it has no teeth and no veins in its leaves, and thicker whiskers`() {
        val mango = Mango().apply { feels(Happening.Right, 0) }.plays(SETTLED_MS)
        val large = mango.drawn(SETTLED_MS)
        val small = mango.drawn(SETTLED_MS, tiny = true)
        assertEquals(large.white() - 1, small.white())
        assertTrue(small.size < large.size)
        assertEquals(WHISKERS, small.count { it.paint == Paint.TIP && it.wide == THICK })
        assertEquals(0, large.count { it.paint == Paint.TIP && it.wide == THICK })
    }

    private data class Stroke(val paint: Paint, val alpha: Float, val wide: Float, val ends: List<Dot>)

    private class KeepsWhatItDraws : Pen {
        val strokes = mutableListOf<Stroke>()
        private val path = mutableListOf<Dot>()
        private var place: (Dot) -> Dot = { it }

        override fun from(x: Float, y: Float) {
            path.clear()
            to(x, y)
        }

        override fun to(x: Float, y: Float) {
            path += place(Dot(x, y))
        }

        override fun bend(byX: Float, byY: Float, x: Float, y: Float) = to(x, y)

        override fun fill(paint: Paint, alpha: Float) = keep(paint, alpha, wide = 0f, path)

        override fun stroke(paint: Paint, wide: Float, alpha: Float) = keep(paint, alpha, wide, path)

        override fun oval(x: Float, y: Float, wide: Float, high: Float, paint: Paint, alpha: Float) {
            val ends = listOf(Dot(x - wide, y), Dot(x + wide, y), Dot(x, y - high), Dot(x, y + high))
            keep(paint, alpha, wide = 0f, ends.map(place))
        }

        override fun around(x: Float, y: Float, turned: Float, wide: Float, high: Float, draw: () -> Unit) {
            val outside = place
            val sine = sin(turned * PI.toFloat() / 180f)
            val cosine = cos(turned * PI.toFloat() / 180f)
            place = { at ->
                val across = at.x * wide
                val down = at.y * high
                outside(Dot(x + across * cosine - down * sine, y + across * sine + down * cosine))
            }
            draw()
            place = outside
        }

        private fun keep(paint: Paint, alpha: Float, wide: Float, ends: List<Dot>) {
            strokes += Stroke(paint, alpha, wide, ends.toList())
        }
    }

    private companion object {
        const val A_PICTURE_MS = 16L
        const val SETTLED_MS = 800L
        const val BEAT_MS = 500L
        const val FAR = 400f
        const val FAR_UP = 480f
        const val FAR_DOWN = 90f
        const val TEETH = 1
        const val WHITES_OF_TWO_EYES = 6
        const val WHISKERS = 6
        const val THICK = 4f
        const val A_LITTLE = 15f
        val WIDE = -Bones.WIDE * 0.4f - A_LITTLE..Bones.WIDE * 0.6f + A_LITTLE
        val HIGH = -Bones.HIGH * 0.95f - A_LITTLE..Bones.HIGH * 0.05f + A_LITTLE
    }
}
