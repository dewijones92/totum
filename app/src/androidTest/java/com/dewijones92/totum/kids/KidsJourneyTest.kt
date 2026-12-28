package com.dewijones92.totum.kids

import androidx.compose.foundation.layout.Box
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import com.dewijones92.totum.di.fake.FakeAppContainer
import com.dewijones92.totum.theme.TotumTheme
import com.dewijones92.totum.ui.TestShots
import com.dewijones92.totum.ui.TopLayers
import com.dewijones92.totum.ui.common.UNLOCK_ICON_TAG
import com.dewijones92.totum.ui.kids.KIDS_CARD_TAG
import com.dewijones92.totum.ui.kids.KIDS_FRIEND_TAG
import com.dewijones92.totum.ui.kids.KIDS_JOURNEY_TAG
import com.dewijones92.totum.ui.kids.KIDS_STOP_TAG
import com.dewijones92.totum.ui.kids.Weather
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class KidsJourneyTest {

    @get:Rule
    val compose = createComposeRule()

    private val games = KidsGamesShown(compose)
    private val full = games.listening.copy(heard = games.listening.pictures.indices.toList())
    private val found = games.finding.copy(found = games.finding.questions.size)
    private val counted = CountRound(Language.WELSH, "🦆", Words.numbers.take(4), counted = listOf(0, 1, 2, 3))

    private val rolling get() = compose.onAllNodesWithTag(KIDS_JOURNEY_TAG).fetchSemanticsNodes().isNotEmpty()

    private fun pass(ms: Long) {
        compose.mainClock.advanceTimeBy(ms)
        compose.waitForIdle()
    }

    private fun moving(first: Round, widthDp: Int = 360, heightDp: Int = 800, check: () -> Unit) =
        games.withAnimations(on = true) {
            compose.mainClock.autoAdvance = false
            games.show(first, widthDp, heightDp)
            compose.mainClock.advanceTimeByFrame()
            check()
        }

    @Test
    fun aFullTrainRollsToTheMeadowAndEverybodyGetsOffWithinEightSeconds() = moving(full) {
        pass(ms = 1_200)
        assertFalse("it left before the last word was over", rolling)
        pass(ms = 400)
        assertTrue("it did not leave", rolling)
        assertEquals("a game can be chosen on the way", 0, games.cards().size)
        pass(ms = 6_600)
        assertFalse("it takes longer than eight seconds", rolling)
        pass(ms = 400)
        games.assertBigEnough(count = 4)
        games.assertBigEnough(count = 5, games.friends())
        TestShots.take("kids-meadow")
    }

    @Test
    fun aTouchSkipsItAtOnce() = moving(full) {
        pass(ms = 3_000)
        assertTrue(rolling)
        compose.onNodeWithTag(KIDS_JOURNEY_TAG).performTouchInput { down(center) }
        compose.mainClock.advanceTimeByFrame()
        compose.mainClock.advanceTimeByFrame()
        assertFalse("a touch did not end it", rolling)
        assertEquals(5, games.friends().size)
        pass(ms = 400)
        games.assertBigEnough(count = 4)
    }

    @Test
    fun aFingerStillOnTheLastPictureDoesNotEndItButANewTouchDoes() = moving(full) {
        val screen = compose.onRoot()
        screen.performTouchInput { down(0, center) }
        pass(ms = 1_600)
        assertTrue("it did not leave", rolling)
        screen.performTouchInput { moveBy(0, Offset(40f, 40f)) }
        pass(ms = 500)
        assertTrue("the finger that was there already ended it", rolling)
        screen.performTouchInput { down(1, topCenter + Offset(0f, 200f)) }
        pass(ms = 100)
        assertFalse("a new finger did not end it", rolling)
        screen.performTouchInput {
            up(1)
            up(0)
        }
    }

    @Test
    fun liftingThatFingerDoesNotEndItEither() = moving(full) {
        compose.onRoot().performTouchInput { down(center) }
        pass(ms = 1_600)
        compose.onRoot().performTouchInput { up() }
        pass(ms = 500)
        assertTrue("lifting the finger ended it", rolling)
    }

    @Test
    fun moreTapsOnTheLastPictureDoNotEndIt() = moving(full) {
        repeat(4) {
            compose.onNodeWithTag("${KIDS_CARD_TAG}5").performClick()
            pass(ms = 300)
        }
        pass(ms = 400)
        assertTrue("it did not leave", rolling)
        pass(ms = 3_000)
        assertTrue("a second tap on the last picture ended it", rolling)
    }

    @Test
    fun aFriendSaysItsWordAgain() = moving(found) {
        pass(ms = 9_000)
        games.assertBigEnough(count = 2, games.friends())
        compose.onNodeWithTag("${KIDS_FRIEND_TAG}1").performClick()
        assertEquals(listOf(games.clip("dinosaur")), games.voice.said.last())
    }

    @Test
    fun everyCountedDuckGetsOffAndSaysItsOwnNumber() = moving(counted) {
        pass(ms = 9_000)
        games.assertBigEnough(count = 4, games.friends())
        listOf("one", "two", "three", "four").forEachIndexed { nth, number ->
            compose.onNodeWithTag("$KIDS_FRIEND_TAG$nth").performClick()
            assertEquals(listOf(games.clip(number)), games.voice.said.last())
        }
    }

    @Test
    fun withAnimationsOffNobodyTravelsAndTheFriendsAreSimplyThere() = games.withAnimations(on = false) {
        compose.mainClock.autoAdvance = false
        games.show(full)
        repeat(30) {
            pass(ms = 100)
            assertFalse("it moves with animations off", rolling)
        }
        games.assertBigEnough(count = 4)
        games.assertBigEnough(count = 5, games.friends())
    }

    @Test
    fun onANarrowPhoneFewerStayButEachIsBigEnough() = moving(full, widthDp = 320, heightDp = 600) {
        pass(ms = 9_000)
        games.assertBigEnough(count = 4)
        games.assertBigEnough(count = 4, games.friends())
        TestShots.take("kids-meadow-narrow")
    }

    @Test
    fun sidewaysThereIsRoomForAllSix() = moving(full, widthDp = 800, heightDp = 360) {
        pass(ms = 4_900)
        TestShots.take("kids-journey-sideways")
        pass(ms = 4_100)
        games.assertBigEnough(count = 4)
        games.assertBigEnough(count = 6, games.friends())
        TestShots.take("kids-meadow-sideways")
    }

    @Test
    fun turnedUprightOnlyAsManyStayAsAreBigEnough() = moving(full, widthDp = 800, heightDp = 360) {
        pass(ms = 9_000)
        assertEquals(6, games.friends().size)
        games.turn(widthDp = 360, heightDp = 800)
        pass(ms = 1_000)
        games.assertBigEnough(count = 5, games.friends())
        games.turn(widthDp = 800, heightDp = 360)
        pass(ms = 1_000)
        assertEquals("the one who had no room is back", 6, games.friends().size)
    }

    @Test
    fun onATabletItRollsToo() = moving(full, widthDp = 900, heightDp = 1200) {
        pass(ms = 3_600)
        TestShots.take("kids-journey-tablet")
        pass(ms = 5_400)
        games.assertBigEnough(count = 6, games.friends())
        TestShots.take("kids-meadow-tablet")
    }

    @Test
    fun aJourneyInEveryWeather() = theWay(dark = false)

    @Test
    fun aJourneyInEveryWeatherAtNight() = theWay(dark = true)

    private fun theWay(dark: Boolean) = games.withAnimations(on = true) {
        val night = if (dark) "-night" else ""
        compose.mainClock.autoAdvance = false
        games.showFour(dark, listOf(full, found, counted, full).zip(Weather.entries))
        compose.mainClock.advanceTimeByFrame()
        pass(ms = 3_200)
        TestShots.take("kids-journey-1-bridge$night")
        pass(ms = 600)
        TestShots.take("kids-journey-2-tunnel$night")
        pass(ms = 1_200)
        TestShots.take("kids-journey-3-arriving$night")
        pass(ms = 2_100)
        TestShots.take("kids-journey-4-hopping$night")
        pass(ms = 2_000)
        TestShots.take("kids-journey-5-there$night")
    }

    @Test
    fun aGrownUpCanLeaveInTheMiddleOfIt() = games.withAnimations(on = true) {
        val container = FakeAppContainer()
        container.kidsCorner.pastTheLessons()
        compose.mainClock.autoAdvance = false
        compose.setContent { TotumTheme(darkTheme = false) { Box { TopLayers(container, still = false) {} } } }
        compose.runOnIdle { container.kidsCorner.start("test") }
        pass(ms = 500)
        games.touch("${KIDS_STOP_TAG}games")
        pass(ms = 3_000)
        games.tap(0)
        pass(ms = 1_000)
        repeat(6) { spot ->
            games.tap(spot)
            pass(ms = 200)
        }
        pass(ms = 2_000)
        assertTrue("the train is not on its way", rolling)
        compose.onNodeWithTag(UNLOCK_ICON_TAG).assertIsDisplayed().performTouchInput { down(center) }
        pass(ms = 3_500)
        assertFalse("the way out does not work on the way", container.kidLock.locked.value)
    }
}
