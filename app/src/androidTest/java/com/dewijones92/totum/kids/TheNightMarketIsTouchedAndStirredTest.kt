package com.dewijones92.totum.kids

import androidx.compose.ui.test.junit4.createComposeRule
import com.dewijones92.totum.ui.TestShots
import com.dewijones92.totum.ui.kids.KIDS_BOWL_TAG
import com.dewijones92.totum.ui.kids.KIDS_LANTERN_TAG
import com.dewijones92.totum.ui.kids.KIDS_POT_TAG
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class TheNightMarketIsTouchedAndStirredTest {

    @get:Rule
    val compose = createComposeRule()

    private val games = KidsGamesShown(compose)
    private val stops = PlaysTheStops(compose, games)
    private val settings = KidsSettings()

    private fun at(stop: Stop, movement: Movement, size: Step) {
        games.progress = Progress().resize(movement, size, settings.languages)
        games.showTheVoyage(stops.at(stop), settings = settings)
        stops.open(stop)
    }

    private fun isFinished() = !games.stillThere("${KIDS_LANTERN_TAG}0")

    @Test
    fun aLanternOfTheWrongColourLightsNothingAndTheRightOneGoesOn() {
        at(Stop.LANTERNS, Movement.TOUCH, Step.FIRST)
        val row = games.voice.said.last().map { it.word }
        val colours = Mixed.entries.map { it.word }.filter { it in row }
        val (asked, other) = row.distinct().map { "$KIDS_LANTERN_TAG${colours.indexOf(it)}" }
        repeat(3) { games.touch(other) }
        assertEquals("the wrong colour is no miss", 3, games.misses)
        games.assertSays(row.first().value)
        games.touch(asked)
        games.touch(other)
        assertEquals("the right colour is a miss", 3, games.misses)
        games.untilItEnds()
        assertTrue("two right touches do not finish the row", isFinished())
    }

    @Test
    fun theThirdColourComesOnlyByStirringAndTheLargestSizeTakesThreeTurns() {
        at(Stop.PAINTS, Movement.TURN, Step.SIXTH)
        val wanted = stops.market.wanted()
        fun isMade() = games.voice.said.flatten().any { it.word == wanted.word }
        wanted.from.forEach { games.touch("$KIDS_POT_TAG${it.ordinal}") }
        games.voice.said.clear()
        assertFalse("a pot can still be carried", games.stillThere(KIDS_POT_TAG))
        stops.market.stirs(turns = 1f)
        TestShots.take("kids-paints-stirred-once")
        stops.market.stirs(turns = 1.5f)
        assertTrue("it is done too early", games.stillThere(KIDS_BOWL_TAG))
        assertFalse("the colour is said too early", isMade())
        stops.market.stirs(turns = 1f)
        assertFalse("three turns are not enough", games.stillThere(KIDS_BOWL_TAG))
        assertTrue("$wanted is not said", isMade())
    }
}
