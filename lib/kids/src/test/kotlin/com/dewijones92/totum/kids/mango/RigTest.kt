package com.dewijones92.totum.kids.mango

import com.dewijones92.totum.kids.Dot
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.hypot

class RigTest {
    private val moods = listOf(
        Mood.Rests, Mood.Listens, Mood.Thinks, Mood.Points(Dot(1f, -0.5f)), Mood.Dances(500), Mood.Juggles, Mood.Sleeps,
        Mood.Yawns, Mood.Cheers, Mood.Curious, Mood.Surprised, Mood.Slides,
    ) + Spot.entries.flatMap { spot -> (0..3).map { Mood.Tickled(spot, it) } }

    private fun Rig.plays(mood: Mood, ms: Long, everyMs: Long = 16) = apply {
        for (now in 0..ms step everyMs) moves(mood, now, now, everyMs)
    }

    private fun Rig.joints() = Joint.entries.map(::get)

    @Test
    fun `no mood and no late picture throws a limb away`() {
        moods.forEach { mood ->
            listOf(8L, 16L, 90L, 4_000L).forEach { everyMs ->
                val far = Rig().plays(mood, 20_000, everyMs).joints()
                assertTrue("$mood at $everyMs: $far", far.all { it in -400f..400f })
            }
        }
    }

    @Test
    fun `the tip of the tail comes after its root`() {
        val rig = Rig().plays(Mood.Sleeps, 160)
        val root = rig[Joint.TAIL_ROOT] / 20f
        val tip = rig[Joint.TAIL_TIP] / 40f
        assertTrue("root $root, tip $tip", root > tip)
    }

    @Test
    fun `with less movement it takes the pose at once and holds it`() {
        moods.forEach { mood ->
            val rig = Rig(still = true)
            rig.moves(mood, 0, 0, 16)
            val first = rig.joints()
            rig.moves(mood, 700, 9_700, 16)
            assertEquals(first, rig.joints())
        }
    }

    @Test
    fun `it blinks now and then, and briefly`() {
        val shut = (0L..60_000L step 10).map(::blinks)
        val blinks = shut.zipWithNext().count { (before, now) -> !before && now }
        assertTrue("$blinks in a minute", blinks in 12..30)
        assertTrue(shut.count { it } < shut.size / 10)
    }

    @Test
    fun `the eyes follow a finger, and not in its sleep`() {
        val finger = Dot(-1f, 0.5f)
        val awake = Rig().apply { this.finger = finger }.plays(Mood.Rests, 1_500)
        assertEquals(-1f, awake[Joint.LOOK_X], 0.1f)
        val asleep = Rig().apply { this.finger = finger }.plays(Mood.Sleeps, 1_500)
        assertEquals(0f, asleep[Joint.LOOK_X], 0.1f)
    }

    @Test
    fun `it stands on the ground unless it jumps`() {
        val stands = Bones().apply { follow(Rig().plays(Mood.Listens, 1_500)) }
        assertEquals(-4f, stands.feet.y(0), 2f)
        val jumps = Bones().apply { follow(Rig().plays(Mood.Surprised, 500)) }
        assertTrue(jumps.feet.y(0) < -30f)
    }

    @Test
    fun `every mood keeps Mango inside its frame`() {
        moods.forEach { mood ->
            val bones = Bones().apply { follow(Rig().plays(mood, 700)) }
            val tail = (0 until bones.tail.size).map { bones.tail.x(it) to bones.tail.y(it) }
            tail.forEach { (x, y) -> assertTrue("$mood: tail at $x, $y", x in -330f..300f && y in -380f..40f) }
            assertTrue("$mood: head at ${bones.headY}", bones.headY in -350f..-60f)
            tail.zipWithNext { (x, y), (toX, toY) -> assertTrue(hypot(toX - x, toY - y) < 70f) }
        }
    }

    @Test
    fun `no jump goes over the top of its frame`() {
        moods.forEach { mood ->
            val rig = Rig()
            val bones = Bones()
            for (now in 0L..2_600L step 16) {
                rig.moves(mood, now, now, 16)
                bones.follow(rig)
                assertTrue("$mood at $now: ${bones.headY}", bones.headY - TUFT > -Bones.HIGH * 0.95f)
            }
        }
    }

    @Test
    fun `it points with a long arm, and looks and leans the same way`() {
        listOf(-1f, 1f).forEach { side ->
            val rig = Rig().plays(Mood.Points(Dot(side, 0f)), 900)
            val bones = Bones().apply { follow(rig) }
            val arm = if (side < 0) bones.leftArm else bones.rightArm
            assertTrue("$side: ${arm.x(2)}", arm.x(2) * side > 150f)
            assertTrue(rig[Joint.LOOK_X] * side > 0.9f && rig[Joint.HEAD] * side > 5f && rig[Joint.LEAN] * side > 4f)
        }
    }

    @Test
    fun `a finger finds the nose, the ears, the tummy and the tail`() {
        val bones = Bones().apply { follow(Rig(still = true).plays(Mood.Rests, 16)) }
        assertEquals(Spot.NOSE, bones.spot(bones.headX, bones.headY))
        assertEquals(Spot.EARS, bones.spot(bones.headX - 60f, bones.headY - 46f))
        assertEquals(Spot.BELLY, bones.spot(0f, -70f))
        assertEquals(Spot.TAIL, bones.spot(bones.tail.x(4), bones.tail.y(4)))
        assertEquals(null, bones.spot(-300f, -300f))
    }

    @Test
    fun `the pebble goes up from the hand and comes back to a hand or the tail`() {
        val bones = Bones().apply { follow(Rig(still = true).plays(Mood.Juggles, 16)) }
        repeat(8) { nth ->
            val leaves = Pebble.at(bones, nth * Pebble.THROW_MS)
            val high = Pebble.at(bones, nth * Pebble.THROW_MS + Pebble.THROW_MS / 2)
            val lands = Pebble.at(bones, (nth + 1) * Pebble.THROW_MS - 1)
            val next = Pebble.at(bones, (nth + 1) * Pebble.THROW_MS)
            assertTrue(high.y < minOf(leaves.y, lands.y))
            assertEquals(next.x, lands.x, 2f)
            assertEquals(next.y, lands.y, 2f)
        }
    }

    @Test
    fun `a tickle through the one door is felt where it was`() {
        val mango = Mango()
        mango.moves(16)
        assertEquals(Spot.BELLY, mango.touched(Dot(0f, -70f), 20))
        assertEquals(Mood.Tickled(Spot.BELLY, 0), mango.mood(30))
        assertNotNull(mango.touched(Dot(0f, -205f), 40))
        assertFalse(mango.mood(50) == Mood.Tickled(Spot.BELLY, 0))
    }

    private companion object {
        const val TUFT = 124f
    }
}
