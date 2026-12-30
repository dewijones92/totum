package com.dewijones92.totum.kids

import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.toSize
import com.dewijones92.totum.ui.TestShots
import com.dewijones92.totum.ui.kids.KIDS_BLOCK_TAG
import com.dewijones92.totum.ui.kids.KIDS_BOAT_TAG
import com.dewijones92.totum.ui.kids.KIDS_BONE_TAG
import com.dewijones92.totum.ui.kids.KIDS_DRUM_TAG
import com.dewijones92.totum.ui.kids.KIDS_FISH_TAG
import com.dewijones92.totum.ui.kids.KIDS_FOOD_TAG
import com.dewijones92.totum.ui.kids.KIDS_FRUIT_TAG
import com.dewijones92.totum.ui.kids.KIDS_HELP_TAG
import com.dewijones92.totum.ui.kids.KIDS_KEY_TAG
import com.dewijones92.totum.ui.kids.KIDS_LANTERN_TAG
import com.dewijones92.totum.ui.kids.KIDS_POT_TAG
import com.dewijones92.totum.ui.kids.KIDS_SCENE_TAG
import com.dewijones92.totum.ui.kids.KIDS_SHAPE_TAG
import com.dewijones92.totum.ui.kids.KIDS_SOUND_TAG
import com.dewijones92.totum.ui.kids.KIDS_STAR_TAG
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.Parameterized

@RunWith(Parameterized::class)
class TheLargestFitsTheSmallestScreenTest(
    private val wide: Int,
    private val high: Int,
    private val moves: Boolean,
) {

    @get:Rule
    val compose = createComposeRule()

    private val games = KidsGamesShown(compose)
    private val stops = PlaysTheStops(compose, games)

    private fun SemanticsNode.place() = Rect(positionInRoot, size.toSize())

    private fun wrongAt(stop: Stop): List<String> {
        val tag = THINGS[stop] ?: return emptyList()
        val things = games.shown(tag)
        val seen = things.count { it.boundsInRoot.size == it.place().size }
        val small = games.sidesOf(tag).filter { it < A_FINGER_DP }
        val near = things.flatMapIndexed { nth, one ->
            things.drop(nth + 1).filter { other ->
                val apart = (one.place().center - other.place().center).getDistance()
                apart < one.place().minDimension - A_PIXEL
            }
        }
        return listOfNotNull(
            "$stop shows nothing to take".takeIf { things.isEmpty() },
            "$stop: only $seen of ${things.size} are wholly on the screen".takeIf { seen < things.size },
            "$stop: $small dp is small for a finger".takeIf { small.isNotEmpty() },
            "$stop: ${near.size} lie on another".takeIf { near.isNotEmpty() },
        )
    }

    private fun picture(stop: Stop, more: String = "") {
        if (moves) TestShots.take("kids-largest-${stop.name.lowercase()}$more-$wide")
    }

    private fun heldAtTheTop() = Movement.entries.fold(Progress()) { so, movement ->
        so.resize(movement, Step.SIXTH, games.settings.languages).holdSize(movement, true, games.settings.languages)
    }

    @Test
    fun everyPlaceIsPlayedToItsEndAtItsLargestSize() = games.withAnimations(on = moves) {
        games.progress = heldAtTheTop()
        games.barsDp = BARS
        games.showTheVoyage(stops.at(Stop.DIG), widthDp = wide, heightDp = high)
        val wrong = Stop.entries.filter { it in Stop.DIG..Stop.FEELINGS }.flatMap { stop ->
            stops.open(stop)
            if (stop.grows != null) assertEquals("$stop", Step.SIXTH, games.sizeOf(stop))
            val here = wrongAt(stop)
            picture(stop)
            if (stop == Stop.TOWER) {
                val last = games.shown(KIDS_BLOCK_TAG).size - 1
                repeat(last) { games.touch("$KIDS_BLOCK_TAG$it") }
                picture(stop, more = "-nearly")
                games.touch("$KIDS_BLOCK_TAG$last")
                games.untilItEnds()
            } else {
                stops.play(stop)
            }
            if (stop.endsItsChapter) games.touch(KIDS_SCENE_TAG)
            assertTrue("$stop cannot be finished", stop in games.voyage.stickers)
            here
        }
        assertEquals(emptyList<String>(), wrong)
    }

    companion object {
        private const val A_FINGER_DP = 47.5f
        private const val A_PIXEL = 1f
        private const val BARS = 24
        private val THINGS = mapOf(
            Stop.BONES to KIDS_BONE_TAG,
            Stop.FEED to KIDS_FOOD_TAG,
            Stop.BRIDGE to KIDS_SHAPE_TAG,
            Stop.BOATS to KIDS_BOAT_TAG,
            Stop.TOWER to KIDS_BLOCK_TAG,
            Stop.PIANO to KIDS_KEY_TAG,
            Stop.ECHO to KIDS_DRUM_TAG,
            Stop.SOUNDS to KIDS_SOUND_TAG,
            Stop.WHALES to KIDS_FISH_TAG,
            Stop.STARS to KIDS_STAR_TAG,
            Stop.STALL to KIDS_FRUIT_TAG,
            Stop.LANTERNS to KIDS_LANTERN_TAG,
            Stop.PAINTS to KIDS_POT_TAG,
            Stop.FEELINGS to KIDS_HELP_TAG,
        )

        @JvmStatic
        @Parameterized.Parameters(name = "{0}x{1} moves {2}")
        fun screens() = listOf(360 to 640, 640 to 360).flatMap { (wide, high) ->
            listOf(true, false).map { arrayOf<Any>(wide, high, it) }
        }
    }
}
