package com.dewijones92.totum.kids

import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onLast
import com.dewijones92.totum.ui.TestShots
import com.dewijones92.totum.ui.kids.KIDS_BLOCK_TAG
import com.dewijones92.totum.ui.kids.KIDS_HOME_TAG
import com.dewijones92.totum.ui.kids.KIDS_LOOSE_TAG
import com.dewijones92.totum.ui.kids.KIDS_MANGO_TAG
import com.dewijones92.totum.ui.kids.KIDS_PLAN_TAG
import com.dewijones92.totum.ui.kids.KIDS_WORD_TAG
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.Parameterized
import kotlin.math.abs

@RunWith(Parameterized::class)
class TheCastleStandsOnTheSandTest(private val wide: Int, private val high: Int, private val bars: Int?) {

    @get:Rule
    val compose = createComposeRule()

    private val games = KidsGamesShown(compose)
    private val stops = PlaysTheStops(compose, games)

    private fun shown(tag: String): Map<String, SemanticsNode> = games.shown(tag, inside = true).associateBy {
        it.config[SemanticsProperties.TestTag].removePrefix(tag)
    }

    private fun placesOf(tag: String): Map<String, Rect> = shown(tag).mapValues { it.value.boundsInRoot }

    private fun opensTheLargest() {
        games.progress = Progress().resize(Movement.DRAG, Step.SIXTH, games.settings.languages)
        games.barsDp = bars
        games.showTheVoyage(stops.at(Stop.TOWER), widthDp = wide, heightDp = high)
        stops.open(Stop.TOWER)
        games.untilItIsQuiet()
    }

    @Test
    fun theCastleStandsOnTheSandAndTheBlocksAreAsLargeAsTheirPlaces() = games.withAnimations(on = false) {
        opensTheLargest()
        val planned = shown(KIDS_PLAN_TAG)
        val loose = shown(KIDS_LOOSE_TAG)
        TestShots.take("kids-castle-largest-$wide")
        assertEquals("a floor or a block is missing", FLOORS, planned.size)
        assertEquals(planned.keys, loose.keys)
        planned.forEach { (floor, place) ->
            val (block, wanted) = loose.getValue(floor).size to place.size
            val off = maxOf(abs(block.width - wanted.width), abs(block.height - wanted.height))
            assertTrue("block $floor is $block, its place is $wanted", off <= A_PIXEL)
        }
        val screen = compose.onAllNodes(isRoot()).onLast().fetchSemanticsNode()
        val pxPerDp = screen.size.width / wide.toFloat()
        val sand = high * pxPerDp * SAND_BEGINS
        assertTrue("the castle hangs over the sand", planned.values.maxOf { it.boundsInRoot.bottom } > sand)
    }

    @Test
    fun theBlocksLieClearOfTheWordTheAnimalAndTheWayHome() = games.withAnimations(on = false) {
        opensTheLargest()
        val others = listOf(KIDS_WORD_TAG, KIDS_MANGO_TAG, KIDS_HOME_TAG).associateWith { placesOf(it).values }
        others.forEach { (tag, places) -> assertTrue("$tag is not there", places.isNotEmpty()) }
        val covered = placesOf(KIDS_BLOCK_TAG).flatMap { (nth, block) ->
            others.filterValues { places -> places.any(block::overlaps) }.keys.map { "block $nth lies over $it" }
        }
        assertEquals(emptyList<String>(), covered)
    }

    @Test
    fun theHalfBuiltCastleIsSeenAndCanBeFinished() = games.withAnimations(on = false) {
        opensTheLargest()
        repeat(FLOORS / 2 + 1) { games.touch("$KIDS_BLOCK_TAG$it") }
        TestShots.take("kids-castle-half-$wide")
        (FLOORS / 2 + 1 until FLOORS).forEach { games.touch("$KIDS_BLOCK_TAG$it") }
        games.untilItEnds()
        assertTrue("the castle cannot be finished", Stop.TOWER in games.voyage.stickers)
    }

    companion object {
        private const val FLOORS = 5
        private const val A_PIXEL = 1
        private const val SAND_BEGINS = 0.63f

        @JvmStatic
        @Parameterized.Parameters(name = "{0}x{1}")
        fun screens() = listOf(
            arrayOf<Any?>(640, 360, 24),
            arrayOf<Any?>(360, 640, 24),
            arrayOf<Any?>(1280, 800, null),
            arrayOf<Any?>(800, 1280, null),
        )
    }
}
