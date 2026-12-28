package com.dewijones92.totum.kids

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import com.dewijones92.totum.ui.TestShots
import com.dewijones92.totum.ui.kids.KIDS_BABY_TAG
import com.dewijones92.totum.ui.kids.KIDS_BLOCK_TAG
import com.dewijones92.totum.ui.kids.KIDS_BOAT_TAG
import com.dewijones92.totum.ui.kids.KIDS_BONE_TAG
import com.dewijones92.totum.ui.kids.KIDS_FOOD_TAG
import com.dewijones92.totum.ui.kids.KIDS_HOME_TAG
import com.dewijones92.totum.ui.kids.KIDS_MAP_TAG
import com.dewijones92.totum.ui.kids.KIDS_MUD_TAG
import com.dewijones92.totum.ui.kids.KIDS_NEST_TAG
import com.dewijones92.totum.ui.kids.KIDS_SAND_TAG
import com.dewijones92.totum.ui.kids.KIDS_SHAPE_TAG
import com.dewijones92.totum.ui.kids.KIDS_STOP_TAG
import com.dewijones92.totum.ui.kids.KIDS_WALL_TAG
import com.dewijones92.totum.ui.kids.KIDS_WORLD_TAG
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class WorldsTest {

    @get:Rule
    val compose = createComposeRule()

    private val games = KidsGamesShown(compose)
    private val stops = PlaysTheStops(compose, games)

    private fun at(stop: Stop) =
        Voyage(train = stop, stickers = Stop.entries.filter { it < stop }.toSet(), patches = 1, candles = 1)

    private fun open(stop: Stop) = games.touch("$KIDS_STOP_TAG${stop.name.lowercase()}")

    private fun theMapIsThere() = compose.onNodeWithTag(KIDS_MAP_TAG).assertIsDisplayed()

    private fun bothWaysUp(stop: Stop, half: () -> Unit) {
        val name = stop.name.lowercase()
        games.showTheVoyage(at(stop), widthDp = 1280, heightDp = 800)
        open(stop)
        TestShots.take("kids-$name-tablet")
        half()
        TestShots.take("kids-$name-tablet-half")
        games.touch(KIDS_HOME_TAG)
        games.turn(widthDp = 360, heightDp = 800)
        compose.waitForIdle()
        open(stop)
        half()
        TestShots.take("kids-$name")
        games.touch(KIDS_HOME_TAG)
        games.turn(widthDp = 800, heightDp = 360)
        compose.waitForIdle()
        open(stop)
        half()
        TestShots.take("kids-$name-sideways")
        assertEquals("a stop that was left counts as done", stop, games.voyage.train)
    }

    @Test
    fun bonesAreDugUp() = bothWaysUp(Stop.DIG) { stops.rubOne(KIDS_SAND_TAG) }

    @Test
    fun aDinosaurIsPutTogether() = bothWaysUp(Stop.BONES) { stops.most(KIDS_BONE_TAG) }

    @Test
    fun theDinosaursAreFed() = bothWaysUp(Stop.FEED) { games.touch("${KIDS_FOOD_TAG}0") }

    @Test
    fun theEggsHatch() = bothWaysUp(Stop.EGG) { stops.rubOne(KIDS_NEST_TAG) }

    @Test
    fun theBridgeIsBuiltFromShapes() = bothWaysUp(Stop.BRIDGE) { stops.most(KIDS_SHAPE_TAG) }

    @Test
    fun theBoatsAreSortedByColour() = bothWaysUp(Stop.BOATS) { stops.most(KIDS_BOAT_TAG) }

    @Test
    fun theTrainIsWashed() = bothWaysUp(Stop.WASH) { stops.rubOne(KIDS_MUD_TAG) }

    @Test
    fun theCastleIsStacked() = bothWaysUp(Stop.TOWER) { stops.most(KIDS_BLOCK_TAG) }

    @Test
    fun aFingerThatStrokesAnEggHatchesIt() {
        games.showTheVoyage(at(Stop.EGG))
        open(Stop.EGG)
        compose.onNodeWithTag("${KIDS_BABY_TAG}0-in").assertIsDisplayed()
        compose.onNodeWithTag(KIDS_NEST_TAG).performTouchInput {
            down(Offset(width * 0.1f, height * 0.84f))
            repeat(12) { nth -> repeat(4) { moveBy(Offset(width * 0.05f * if (nth % 2 == 0) 1f else -1f, 0f)) } }
            up()
        }
        compose.waitForIdle()
        compose.onNodeWithTag("${KIDS_BABY_TAG}0-out").assertIsDisplayed()
        assertEquals("dinosaur", games.voice.said.last().single().word.value)
    }

    @Test
    fun aWrongFoodSpringsBackAndTheWordIsSaidAgain() {
        games.showTheVoyage(at(Stop.FEED))
        open(Stop.FEED)
        val asked = games.voice.said.flatten().last().word
        games.touch("${KIDS_FOOD_TAG}1")
        compose.onNodeWithTag("${KIDS_FOOD_TAG}1").assertIsDisplayed()
        assertEquals("the word that is asked for is said again", asked, games.voice.said.flatten().last().word)
        games.touch("${KIDS_FOOD_TAG}0")
        compose.onNodeWithTag("${KIDS_FOOD_TAG}0").assertDoesNotExist()
        assertFalse("the next one is asked for", games.voice.said.flatten().last().word == asked)
    }

    @Test
    fun theCastleGrowsFromTheBiggestBlockAndCounts() {
        games.showTheVoyage(at(Stop.TOWER))
        open(Stop.TOWER)
        games.touch("${KIDS_BLOCK_TAG}2")
        compose.onNodeWithTag("${KIDS_WALL_TAG}2", useUnmergedTree = true).assertDoesNotExist()
        games.touch("${KIDS_BLOCK_TAG}0")
        compose.onNodeWithTag("${KIDS_WALL_TAG}0", useUnmergedTree = true).assertIsDisplayed()
        assertEquals("one", games.voice.said.last().single().word.value)
    }

    @Test
    fun theHarderLevelsHaveMoreToDo() {
        val hard = Game.entries.fold(Progress()) { all, game ->
            Language.entries.fold(all) { done, language -> done.set(Skill.of(game, language), Step.entries.last()) }
        }
        games.progress = hard
        games.showTheVoyage(at(Stop.BOATS), widthDp = 1280, heightDp = 800)
        open(Stop.BOATS)
        compose.onNodeWithTag("${KIDS_BOAT_TAG}5").assertIsDisplayed()
        TestShots.take("kids-boats-hard-tablet")
        games.turn(widthDp = 360, heightDp = 800)
        compose.waitForIdle()
        TestShots.take("kids-boats-hard")
        games.touch(KIDS_HOME_TAG)
        open(Stop.FEED)
        TestShots.take("kids-feed-hard")
    }

    @Test
    fun theWorldsTurnBothWaysAndOnlyWhatWasReachedIsThere() {
        games.showTheVoyage(at(Stop.BONES))
        TestShots.take("kids-map-valley")
        compose.onNodeWithTag("${KIDS_WORLD_TAG}harbour").assertDoesNotExist()
        games.touch("${KIDS_WORLD_TAG}birthday")
        compose.onNodeWithTag("${KIDS_STOP_TAG}patch").assertIsDisplayed()
        compose.onNodeWithTag("${KIDS_WORLD_TAG}birthday").assertDoesNotExist()
        TestShots.take("kids-map-birthday-with-a-sign")
        games.touch("${KIDS_WORLD_TAG}valley")
        open(Stop.EGG)
        theMapIsThere()
        assertEquals("a place that is not reached opens nothing", Stop.BONES, games.voyage.train)
    }

    @Test
    fun theHarbourOnATabletAndSideways() {
        games.showTheVoyage(at(Stop.WASH), widthDp = 1280, heightDp = 800)
        TestShots.take("kids-map-harbour-tablet")
        games.touch("${KIDS_WORLD_TAG}valley")
        TestShots.take("kids-map-valley-tablet")
        games.turn(widthDp = 800, heightDp = 360)
        compose.waitForIdle()
        TestShots.take("kids-map-valley-sideways")
        listOf("birthday", "harbour").forEach {
            compose.onNodeWithTag("$KIDS_WORLD_TAG$it").assertIsDisplayed()
        }
        assertTrue(games.flagsOverPlaces().isEmpty())
    }

    @Test
    fun everyChapterOpensWithItsOwnScene() {
        val next = at(Stop.BRIDGE).copy(lesson = null)
        games.showTheVoyage(next, widthDp = 1280, heightDp = 800, fromTheVeryStart = true)
        open(Stop.BRIDGE)
        TestShots.take("kids-story-opens-harbour")
        assertEquals("bridge", games.voice.said.last().single().word.value)
    }
}
