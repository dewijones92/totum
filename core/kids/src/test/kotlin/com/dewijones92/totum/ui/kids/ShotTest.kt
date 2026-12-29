package com.dewijones92.totum.ui.kids

import androidx.compose.ui.unit.Dp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ShotTest {
    private val phones = listOf(320 to 568, 360 to 780, 411 to 890, 800 to 340, 900 to 1180).map { (wide, high) ->
        Stage(wide.toFloat(), high.toFloat(), tallest = minOf(150f, high * 0.2f))
    }
    private val everyRide = phones.flatMap { stage -> (2..10).map { stage to it } }
    private val steps = (0..100).map { it / 100f * Trip.WAY }

    private fun Shot.ends(wagons: Int) = start + unit * (wagons + ENGINE_LENGTH)

    @Test
    fun `the journey begins where the train of the round stands and ends with the size of the first screen`() =
        everyRide.forEach { (stage, wagons) ->
            assertEquals(stage.whole(wagons), stage.onTheWay(0f, wagons))
            assertEquals(stage.arrived(wagons), stage.onTheWay(Trip.WAY, wagons))
            assertEquals(stage.atRest(wagons).unit, stage.arrived(wagons).unit, 0f)
        }

    @Test
    fun `the train is at least as large on the way as on the first screen, but for the start and the bridge`() =
        everyRide.forEach { (stage, wagons) ->
            steps.filter { it in 0.32f..0.42f || it >= 1.2f }.forEach { way ->
                val now = stage.onTheWay(way, wagons).unit
                assertTrue("$now at $way on $stage", now >= stage.atRest(wagons).unit - TINY)
            }
        }

    @Test
    fun `at the bridge every wagon is seen`() = everyRide.forEach { (stage, wagons) ->
        val shot = stage.onTheWay(way = 0.82f, wagons)
        assertTrue("$shot on $stage", shot.start >= 0f && shot.ends(wagons) <= stage.wide)
    }

    @Test
    fun `in the evening the whole train is in the picture, with room for Mango`() = phones.forEach { stage ->
        val shot = stage.abed(wagons = 3)
        val room = if (stage.wide > stage.high) stage.wide * 0.65f else stage.wide
        assertTrue("$shot on $stage", shot.start >= 0f && shot.ends(wagons = 3) <= room + TINY)
        assertTrue("it is too tall: $shot on $stage", shot.unit * TALL <= stage.high * 0.36f + TINY)
    }

    @Test
    fun `the engine is always in the picture`() = everyRide.forEach { (stage, wagons) ->
        steps.map { stage.onTheWay(it, wagons) }.forEach { shot ->
            assertTrue("$shot on $stage", shot.start >= 0f && shot.start + shot.unit * ENGINE_LENGTH <= stage.wide)
            assertTrue("it is too tall: $shot on $stage", shot.lift + shot.unit * TALL <= stage.high)
        }
    }

    @Test
    fun `however long the train, the first screen shows the engine and three wagons in full size`() =
        phones.forEach { stage ->
            assertEquals(stage.atRest(wagons = 3).unit, stage.atRest(wagons = 10).unit, 0f)
            assertTrue(stage.atRest(wagons = 10).ends(wagons = 3) <= stage.wide)
        }

    @Test
    fun `in the meadow everybody is large, on the screen, and not on top of one another`() = phones.forEach { stage ->
        (1..roomOn(stage)).forEach { friends ->
            val field = Field(stage, friends, largest = 96f)
            val spots = (0 until friends).map(field::large)
            spots.forEach { spot ->
                assertTrue("$spot on $stage", spot.side >= SMALLEST && spot.foot <= stage.high)
                assertTrue("$spot on $stage", spot.x - spot.side / 2 >= 0f && spot.x + spot.side / 2 <= stage.wide)
            }
            spots.zipWithNext { one, next ->
                assertTrue("two rows", one.foot != next.foot)
                assertTrue("$one hides $next on $stage", next.x - one.x >= one.side / 2)
            }
        }
    }

    @Test
    fun `on the first screen they stand in one row above the train and are still easy to touch`() =
        phones.forEach { stage ->
            val friends = roomOn(stage)
            val field = Field(stage, friends, largest = 96f)
            val spots = (0 until friends).map { field.small(it, train = 100f) }
            assertEquals(setOf(stage.high - 100f), spots.map(Spot::foot).toSet())
            assertTrue("${field.side} on $stage", field.side >= SMALLEST)
            assertTrue(spots.first().x - field.side / 2 >= 0f && spots.last().x + field.side / 2 <= stage.wide)
        }

    private fun roomOn(stage: Stage) = roomFor(Dp(stage.wide))

    private companion object {
        const val SMALLEST = 64f
        const val TINY = 0.01f
    }
}
