package com.dewijones92.totum.kids

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertHasNoClickAction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.click
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.height
import androidx.compose.ui.unit.width
import com.dewijones92.totum.common.Breadcrumbs
import com.dewijones92.totum.ui.TestShots
import com.dewijones92.totum.ui.common.UNLOCK_ICON_TAG
import com.dewijones92.totum.ui.kids.ARRIVES_FIRST_MS
import com.dewijones92.totum.ui.kids.KIDS_EVENING_TAG
import com.dewijones92.totum.ui.kids.KIDS_GARLAND_TAG
import com.dewijones92.totum.ui.kids.KIDS_HOME_TAG
import com.dewijones92.totum.ui.kids.KIDS_MANGO_TAG
import com.dewijones92.totum.ui.kids.KIDS_MAP_TAG
import com.dewijones92.totum.ui.kids.KIDS_STOP_TAG
import com.dewijones92.totum.ui.kids.KIDS_TRAIN_TAG
import com.dewijones92.totum.ui.kids.KIDS_WORD_TAG
import com.dewijones92.totum.ui.kids.NIGHT_FALLS_MS
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class KidsEveningTest {

    @get:Rule
    val compose = createComposeRule()

    private val games = KidsGamesShown(compose)

    @After
    fun tidy() {
        compose.mainClock.autoAdvance = true
    }

    private fun evening() = compose.onNodeWithTag(KIDS_EVENING_TAG)

    private fun nightHasFallen() {
        games.pass(ARRIVES_FIRST_MS + NIGHT_FALLS_MS + YAWNS_MS)
        evening().assertIsDisplayed()
    }

    private fun toTouch() = compose.onAllNodes(
        SemanticsMatcher("can be touched") { it.config.getOrNull(SemanticsActions.OnClick) != null },
    ).fetchSemanticsNodes().mapNotNull { it.config.getOrNull(SemanticsProperties.TestTag) }

    @Test
    fun theRoundIsPlayedToItsEndAndThenOneTouchSaysGoodNight() {
        games.endsInMs = 0
        games.show(games.listening)
        games.tap(0)
        games.pass(LONG_AFTER_MS)
        evening().assertDoesNotExist()
        (1..games.listening.pictures.lastIndex).forEach(games::tap)
        repeat(MOST_SECONDS) {
            if (compose.onAllNodes(isTheEvening).fetchSemanticsNodes().isEmpty()) games.pass(ms = 1_000)
        }
        nightHasFallen()
        assertEquals("something asks the child to go on", listOf(KIDS_EVENING_TAG), toTouch())
        val before = games.voice.said.size
        games.pass(LONG_AFTER_MS)
        assertEquals("the evening speaks by itself", before, games.voice.said.size)
        games.touch(KIDS_EVENING_TAG)
        val said = games.voice.said.last().single()
        assertEquals(Words.goodNight.id, said.word)
        assertEquals("not in the language that is on", true, said.language in KidsSettings().languages)
        TestShots.take("kids-evening")
    }

    @Test
    fun aStopIsNotCutShortAndTheMapGoesToBed() {
        games.showTheVoyage(Voyage(train = Stop.BAKERY), widthDp = 1280, heightDp = 800)
        games.touch("${KIDS_STOP_TAG}bakery")
        games.pass(LONG_AFTER_MS)
        games.endsInMs = 0
        games.pass(LONG_AFTER_MS)
        evening().assertDoesNotExist()
        games.touch(KIDS_HOME_TAG)
        nightHasFallen()
        compose.onNodeWithTag(KIDS_MAP_TAG).assertDoesNotExist()
        TestShots.take("kids-evening-tablet")
    }

    @Test
    fun mangoYawnsOnceAndSleepsOnWhenItIsTouched() = games.withAnimations(on = true) {
        games.endsInMs = 0
        games.showTheVoyage(Voyage(), widthDp = 1280, heightDp = 800)
        compose.mainClock.autoAdvance = false
        Breadcrumbs.clear()
        compose.mainClock.advanceTimeBy(ARRIVES_FIRST_MS + NIGHT_FALLS_MS + YAWNS_MS + FALLS_ASLEEP_MS)
        evening().assertIsDisplayed()
        assertEquals(listOf("Yawns"), games.moods())
        val before = games.voice.said.size
        evening().performTouchInput { click(Offset(width * 0.8f, height * 0.7f)) }
        compose.mainClock.advanceTimeBy(500)
        assertEquals("the touch was not felt", before + 1, games.voice.said.size)
        assertEquals("the touch woke Mango", listOf("Yawns"), games.moods())
        TestShots.take("kids-evening-asleep")
    }

    @Test
    fun aVisitWithoutAnEndHasNoEvening() {
        games.showTheVoyage(Voyage())
        games.pass(A_LONG_VISIT_MS)
        evening().assertDoesNotExist()
        compose.onNodeWithTag(KIDS_MAP_TAG).assertIsDisplayed()
    }

    @Test
    fun theGrownUpsWayOutWorksInTheEvening() {
        games.endsInMs = 0
        games.notPinned = true
        games.showTheVoyage(Voyage(), widthDp = 800, heightDp = 360, letters = 2f)
        nightHasFallen()
        evening().performTouchInput {
            down(Offset(width * 0.5f, height * 0.9f))
            up()
        }
        games.pass(ms = 500)
        val icon = compose.onNodeWithTag(UNLOCK_ICON_TAG).assertIsDisplayed()
        TestShots.take("kids-evening-way-out")
        val said = games.voice.said.size
        icon.performTouchInput { down(center) }
        games.pass(ms = 3_500)
        assertEquals("the hold did not unlock", 1, games.unlocks)
        icon.performTouchInput { up() }
        assertEquals("the hold said good night too", said, games.voice.said.size)
    }

    @Test
    fun mangoAndTheWordStandClearOfTheTrainBothWaysUp() {
        games.endsInMs = 0
        games.showTheVoyage(Voyage(), letters = 2f)
        nightHasFallen()
        assertTheyAreSeen()
        TestShots.take("kids-evening-largest-letters")
        games.turn(widthDp = 800, heightDp = 360)
        compose.waitForIdle()
        assertTheyAreSeen()
        TestShots.take("kids-evening-sideways")
    }

    private fun whereIs(tag: String): Rect = compose.onNode(
        SemanticsMatcher("is a $tag") {
            it.config.getOrNull(SemanticsProperties.TestTag)?.startsWith(tag) == true
        },
        useUnmergedTree = true,
    ).assertIsDisplayed().fetchSemanticsNode().boundsInRoot

    private fun assertTheyAreSeen() {
        val screen = evening().fetchSemanticsNode().boundsInRoot
        val mango = whereIs(KIDS_MANGO_TAG)
        val word = whereIs(KIDS_WORD_TAG)
        val train = whereIs(KIDS_TRAIN_TAG)
        assertEquals("Mango is not whole on the screen", mango, mango.intersect(screen))
        assertEquals("the word is not whole on the screen", word, word.intersect(screen))
        assertTrue("the word $word lies over $mango or $train", word.bottom <= minOf(mango.top, train.top))
        val beside = mango.left >= screen.left + screen.width * RIGHT_OF_THE_TRAIN
        assertTrue("Mango $mango lies on the train $train", mango.bottom <= train.top || beside)
    }

    @Test
    fun aPennantForEveryLevelHangsOverItsGameAndIsNothingToTouch() {
        games.progress = Progress()
            .set(Skill.of(Game.LISTEN, Language.WELSH), Step.FOURTH)
            .set(Skill.of(Game.LISTEN, Language.ENGLISH), Step.FOURTH)
            .set(Skill.of(Game.LISTEN, Language.MANDARIN), Step.FOURTH)
            .set(Skill.of(Game.FIND, Language.WELSH), Step.THIRD)
        games.show(first = null, widthDp = 1280, heightDp = 800)
        val garland = compose.onNodeWithTag("${KIDS_GARLAND_TAG}listen", useUnmergedTree = true)
        garland.assertIsDisplayed().assertHasNoClickAction()
        compose.onNodeWithTag("${KIDS_GARLAND_TAG}find", useUnmergedTree = true).assertIsDisplayed()
        compose.onNodeWithTag("${KIDS_GARLAND_TAG}count", useUnmergedTree = true).assertDoesNotExist()
        val whole = garland.getUnclippedBoundsInRoot()
        assertTrue("the pennants are as large as the flags", whole.height < whole.width / 5)
        TestShots.take("kids-pennants-tablet")
        garland.performTouchInput {
            down(center)
            up()
        }
        compose.waitForIdle()
        compose.onNodeWithTag(KIDS_HOME_TAG).assertIsDisplayed()
    }

    private val isTheEvening = SemanticsMatcher("is the evening") {
        it.config.getOrNull(SemanticsProperties.TestTag) == KIDS_EVENING_TAG
    }

    private companion object {
        const val YAWNS_MS = 2_500L
        const val FALLS_ASLEEP_MS = 1_500L
        const val LONG_AFTER_MS = 4_000L
        const val A_LONG_VISIT_MS = 60_000L
        const val MOST_SECONDS = 25
        const val RIGHT_OF_THE_TRAIN = 0.65f
    }
}
