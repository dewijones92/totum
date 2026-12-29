package com.dewijones92.totum.kids

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import com.dewijones92.totum.ui.TestShots
import com.dewijones92.totum.ui.kids.KIDS_BLOCK_TAG
import com.dewijones92.totum.ui.kids.KIDS_MUD_TAG
import com.dewijones92.totum.ui.kids.KIDS_PLAN_TAG
import com.dewijones92.totum.ui.kids.KIDS_SPONGE_TAG
import com.dewijones92.totum.ui.kids.KIDS_WALL_TAG
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.Parameterized

@RunWith(Parameterized::class)
class WhatIsMadeAndWithWhatIsShownTest(private val wide: Int, private val high: Int) {

    @get:Rule
    val compose = createComposeRule()

    private val games = KidsGamesShown(compose)
    private val stops = PlaysTheStops(compose, games)

    private fun opens(stop: Stop) {
        games.showTheVoyage(stops.at(stop), widthDp = wide, heightDp = high)
        stops.open(stop)
    }

    private fun placesOf(tag: String): Map<Int, Rect> = games.shown(tag).associate {
        it.config[SemanticsProperties.TestTag].removePrefix(tag).toInt() to it.boundsInRoot
    }

    @Test
    fun theOutlineOfTheCastleGivesWayFloorByFloor() {
        opens(Stop.TOWER)
        val planned = placesOf(KIDS_PLAN_TAG)
        assertEquals("the whole castle is not outlined", setOf(0, 1, 2), planned.keys)
        TestShots.take("kids-castle-outline-$wide")
        compose.mainClock.autoAdvance = false
        planned.keys.sorted().forEach { floor ->
            games.touch("$KIDS_BLOCK_TAG$floor")
            games.pass(STANDS_AFTER_MS)
            val still = planned.keys.filter { it > floor }.toSet()
            assertEquals("outlined after floor $floor", still, placesOf(KIDS_PLAN_TAG).keys)
            assertEquals("floor $floor is not where it was outlined", planned[floor], placesOf(KIDS_WALL_TAG)[floor])
            if (floor == 0) TestShots.take("kids-castle-first-floor-$wide")
        }
    }

    @Test
    fun theOutlineIsSeenByItsDashesWithoutAnyColour() {
        opens(Stop.TOWER)
        val pixels = compose.onNodeWithTag("${KIDS_PLAN_TAG}0").captureToImage().toPixelMap()
        val across = (pixels.height * MIDDLE_OF_THE_LINE).toInt()
        val greys = (0 until pixels.height).map { pixels[across, it].luminance() }
            .mapNotNull { if (it < DARK) false else if (it > LIGHT) true else null }
        val changes = greys.zipWithNext().count { (one, next) -> one != next }
        assertTrue("$changes changes between dark and light down the side", changes >= FEWEST_CHANGES)
    }

    @Test
    fun aSpongeLiesThereAndIsUnderTheFingerWhereverItRubs() {
        opens(Stop.WASH)
        fun sponge() = games.shown(KIDS_SPONGE_TAG).single().boundsInRoot
        val board = games.shown(KIDS_MUD_TAG).single().boundsInRoot
        assertTrue("the sponge is not on the board", board.contains(sponge().center))
        TestShots.take("kids-sponge-waits-$wide")
        val mud = compose.onNodeWithTag(KIDS_MUD_TAG)
        mud.performTouchInput { down(Offset(width * 0.5f, height * 0.5f)) }
        listOf(0.2f to 0.8f, 0.4f to 0.6f, 0.7f to 0.5f, 0.6f to 0.9f, 0.5f to 0.7f).forEach { (x, y) ->
            val finger = Offset(board.width * x, board.height * y)
            mud.performTouchInput { moveTo(finger) }
            compose.waitForIdle()
            val away = (sponge().center - board.topLeft - finger).getDistance()
            assertTrue("the sponge is $away px from the finger at $x, $y", away < sponge().width / 4)
        }
        TestShots.take("kids-sponge-rubs-$wide")
        mud.performTouchInput { up() }
    }

    companion object {
        private const val MIDDLE_OF_THE_LINE = 0.035f
        private const val STANDS_AFTER_MS = 1_300L
        private const val DARK = 0.12f
        private const val LIGHT = 0.6f
        private const val FEWEST_CHANGES = 4

        @JvmStatic
        @Parameterized.Parameters(name = "{0}x{1}")
        fun screens() = listOf(arrayOf(1280, 800), arrayOf(360, 800), arrayOf(800, 360))
    }
}
