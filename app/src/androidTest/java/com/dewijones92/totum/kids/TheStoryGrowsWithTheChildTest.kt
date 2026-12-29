package com.dewijones92.totum.kids

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import com.dewijones92.totum.ui.kids.KIDS_BLOCK_TAG
import com.dewijones92.totum.ui.kids.KIDS_HOME_TAG
import com.dewijones92.totum.ui.kids.KIDS_SHAPE_TAG
import com.dewijones92.totum.ui.kids.KIDS_WORLD_TAG
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class TheStoryGrowsWithTheChildTest {

    @get:Rule
    val compose = createComposeRule()

    private val games = KidsGamesShown(compose)
    private val stops = PlaysTheStops(compose, games)
    private val welsh = setOf(Language.WELSH)

    private fun carries() = games.progress.size(Movement.DRAG, welsh).step

    private fun pieces(tag: String) = games.shown(tag).size

    private fun theHarbour(size: Step) {
        games.progress = Progress().resize(Movement.DRAG, size, welsh)
        games.showTheVoyage(stops.at(Stop.PIANO), settings = KidsSettings(languages = welsh))
        games.touch("${KIDS_WORLD_TAG}harbour")
    }

    private fun misses(times: Int) = repeat(times) { games.touch("${KIDS_BLOCK_TAG}2") }

    @Test
    fun aPlaceThatWasTooHardKeepsItsSizeAndTheNextOneIsSmaller() {
        theHarbour(Step.THIRD)
        stops.open(Stop.TOWER)
        assertEquals(4, pieces(KIDS_BLOCK_TAG))
        misses(times = 2)
        assertEquals("two misses are enough", Step.THIRD, carries())
        misses(times = 1)
        assertEquals(Step.SECOND, carries())
        assertEquals("it changed under the child's hands", 4, pieces(KIDS_BLOCK_TAG))
        games.touch(KIDS_HOME_TAG)
        stops.open(Stop.TOWER)
        assertEquals("it changed while it was left", 4, pieces(KIDS_BLOCK_TAG))
        games.touch(KIDS_HOME_TAG)
        stops.open(Stop.BRIDGE)
        assertEquals("the next place is not smaller", 3, pieces(KIDS_SHAPE_TAG))
    }

    @Test
    fun aPieceThatRollsBackMovesNothing() {
        theHarbour(Step.THIRD)
        stops.open(Stop.TOWER)
        repeat(4) {
            compose.onNodeWithTag("${KIDS_BLOCK_TAG}2").performTouchInput {
                down(center)
                moveBy(Offset(0f, -viewConfiguration.touchSlop * 2))
                up()
            }
            games.pass(ms = 1_000)
        }
        assertEquals(Step.THIRD, carries())
        assertEquals(0, games.progress.begun[Stop.TOWER]?.misses)
    }

    @Test
    fun whoTouchedAndThenNeededMangoGetsASmallerOneNext() {
        theHarbour(Step.THIRD)
        stops.open(Stop.TOWER)
        games.touch("${KIDS_BLOCK_TAG}0")
        games.until(atMostMs = 60_000) { pieces(KIDS_BLOCK_TAG) < 3 }
        assertTrue("Mango did not help", pieces(KIDS_BLOCK_TAG) < 3)
        assertEquals(Step.SECOND, carries())
    }

    @Test
    fun aPlaceThatMangoFinishedForNobodyTellsNothing() {
        theHarbour(Step.SECOND)
        val before = games.progress
        stops.open(Stop.TOWER)
        assertNotEquals("it was not begun", before, games.progress)
        games.until(atMostMs = 180_000) { !games.stillThere(KIDS_HOME_TAG) }
        assertEquals("the place is not finished, or it told something", before, games.progress)
    }

    @Test
    fun aChildHearsTheSameWhetherItGrewOrNot() {
        theHarbour(Step.FIRST)
        fun plays(): List<List<Clip>> {
            val from = games.voice.said.size
            stops.open(Stop.TOWER)
            stops.play(Stop.TOWER)
            return games.voice.said.drop(from)
        }
        val stayed = plays()
        assertEquals(Step.FIRST, carries())
        val grew = plays()
        assertEquals(Step.SECOND, carries())
        assertEquals(stayed, grew)
    }
}
