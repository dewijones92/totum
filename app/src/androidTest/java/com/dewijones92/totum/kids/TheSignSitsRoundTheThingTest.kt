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
import com.dewijones92.totum.ui.kids.KIDS_EGG_TAG
import com.dewijones92.totum.ui.kids.KIDS_FISH_TAG
import com.dewijones92.totum.ui.kids.KIDS_FOOD_TAG
import com.dewijones92.totum.ui.kids.KIDS_FRUIT_TAG
import com.dewijones92.totum.ui.kids.KIDS_GLOW_TAG
import com.dewijones92.totum.ui.kids.KIDS_HELP_TAG
import com.dewijones92.totum.ui.kids.KIDS_HERO_TAG
import com.dewijones92.totum.ui.kids.KIDS_HOME_TAG
import com.dewijones92.totum.ui.kids.KIDS_KEY_TAG
import com.dewijones92.totum.ui.kids.KIDS_LANTERN_TAG
import com.dewijones92.totum.ui.kids.KIDS_POT_TAG
import com.dewijones92.totum.ui.kids.KIDS_SHAPE_TAG
import com.dewijones92.totum.ui.kids.KIDS_SOUND_TAG
import com.dewijones92.totum.ui.kids.KIDS_STAR_TAG
import com.dewijones92.totum.ui.kids.KIDS_WORLD_TAG
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.Parameterized

@RunWith(Parameterized::class)
class TheSignSitsRoundTheThingTest(private val wide: Int, private val high: Int) {

    @get:Rule
    val compose = createComposeRule()

    private val games = KidsGamesShown(compose)
    private val stops = PlaysTheStops(compose, games)

    private fun SemanticsNode.place() = Rect(positionInRoot, size.toSize())

    private fun Rect.holds(thing: Rect) =
        left <= thing.left && top <= thing.top && right >= thing.right && bottom >= thing.bottom

    private fun wrongAt(stop: Stop, tag: String): String? {
        games.until { games.stillThere(KIDS_GLOW_TAG) }
        val ring = games.shown(KIDS_GLOW_TAG).singleOrNull()?.place() ?: return "$stop shows no ring"
        val thing = games.shown(tag).map { it.place() }.minBy { (it.center - ring.center).getDistance() }
        val inside = ring.deflate(ring.minDimension * RING_AND_ITS_EDGE)
        return "$stop: the ring $inside does not hold $thing".takeUnless { inside.holds(thing) }
    }

    @Test
    fun theRingHoldsTheThingItMeansInEveryPlaceWithAThingToTake() = games.withAnimations(on = false) {
        games.known = 0
        val everything = Voyage(train = Stop.FIREWORKS, stickers = Stop.entries.toSet(), candles = 1)
        games.showTheVoyage(everything, widthDp = wide, heightDp = high)
        val wrong = Chapter.entries.reversed().flatMap { chapter ->
            if (chapter != Chapter.FESTIVAL) games.touch("$KIDS_WORLD_TAG${chapter.name.lowercase()}")
            chapter.stops.filter(THINGS::containsKey).mapNotNull { stop ->
                stops.open(stop)
                wrongAt(stop, THINGS.getValue(stop)).also {
                    if (it != null) TestShots.take("kids-ring-${stop.name.lowercase()}-$wide")
                    games.touch(KIDS_HOME_TAG)
                }
            }
        }
        assertEquals(emptyList<String>(), wrong)
    }

    companion object {
        private const val RING_AND_ITS_EDGE = 0.06f
        private val THINGS = mapOf(
            Stop.PATCH to KIDS_HERO_TAG,
            Stop.BAKERY to KIDS_EGG_TAG,
            Stop.BONES to KIDS_BONE_TAG,
            Stop.FEED to KIDS_FOOD_TAG,
            Stop.BRIDGE to KIDS_SHAPE_TAG,
            Stop.BOATS to KIDS_BOAT_TAG,
            Stop.TOWER to KIDS_BLOCK_TAG,
            Stop.PIANO to KIDS_KEY_TAG,
            Stop.ECHO to KIDS_DRUM_TAG,
            Stop.SOUNDS to KIDS_SOUND_TAG,
            Stop.WHALES to KIDS_FISH_TAG,
            Stop.TRACE to KIDS_HERO_TAG,
            Stop.RINGS to KIDS_HERO_TAG,
            Stop.STARS to KIDS_STAR_TAG,
            Stop.STALL to KIDS_FRUIT_TAG,
            Stop.LANTERNS to KIDS_LANTERN_TAG,
            Stop.PAINTS to KIDS_POT_TAG,
            Stop.FEELINGS to KIDS_HELP_TAG,
            Stop.RAINBOW to KIDS_HERO_TAG,
        )

        @JvmStatic
        @Parameterized.Parameters(name = "{0}x{1}")
        fun screens() = listOf(arrayOf(360, 800), arrayOf(800, 360), arrayOf(1280, 800))
    }
}
