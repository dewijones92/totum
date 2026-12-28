package com.dewijones92.totum.kids

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.click
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import com.dewijones92.totum.ui.TestShots
import com.dewijones92.totum.ui.kids.KIDS_BAKERY_DRIVER_TAG
import com.dewijones92.totum.ui.kids.KIDS_CARD_TAG
import com.dewijones92.totum.ui.kids.KIDS_HINT_TAG
import com.dewijones92.totum.ui.kids.KIDS_HOME_TAG
import com.dewijones92.totum.ui.kids.KIDS_MARK_RIGHT_TAG
import com.dewijones92.totum.ui.kids.KIDS_MARK_WRONG_TAG
import com.dewijones92.totum.ui.kids.KIDS_PARTY_DRIVER_TAG
import com.dewijones92.totum.ui.kids.KIDS_PLANE_DRIVER_TAG
import com.dewijones92.totum.ui.kids.KIDS_PLANE_TAG
import com.dewijones92.totum.ui.kids.KIDS_STAR_LIT_TAG
import com.dewijones92.totum.ui.kids.KIDS_STOP_TAG
import com.dewijones92.totum.ui.kids.KIDS_STREAK_TAG
import com.dewijones92.totum.ui.kids.KIDS_TRACTOR_DRIVER_TAG
import org.junit.After
import org.junit.Rule
import org.junit.Test

class KidsEducationAndFaceTest {
    @get:Rule
    val compose = createComposeRule()

    private val games = KidsGamesShown(compose)

    @After
    fun tidy() {
        compose.mainClock.autoAdvance = true
    }

    @Test
    fun findShowsWrongIndicatorHintHaloRightTickAndStreakStars() {
        games.progress = Progress(rewards = Reward.entries.toSet())
        val round = FindRound(
            Language.WELSH,
            listOf(
                Question(games.picture("train"), listOf("dog", "egg", "cat").map(games::picture), place = 0),
                Question(games.picture("dinosaur"), listOf("dog", "egg", "cat").map(games::picture), place = 1),
                Question(games.picture("cow"), listOf("dog", "egg", "cat").map(games::picture), place = 2),
            ),
            offered = 4,
        )
        games.show(round, driver = aDriver())
        compose.onNodeWithTag(KIDS_STREAK_TAG).assertIsDisplayed()

        games.tap(1)
        compose.onNodeWithTag("${KIDS_MARK_WRONG_TAG}1", useUnmergedTree = true).assertIsDisplayed()
        TestShots.take("kids-indicator-wrong")

        games.tap(2)
        compose.onNodeWithTag("${KIDS_HINT_TAG}0", useUnmergedTree = true).assertIsDisplayed()
        TestShots.take("kids-indicator-hint")

        compose.mainClock.autoAdvance = false
        compose.onNodeWithTag("${KIDS_CARD_TAG}0").performClick()
        compose.mainClock.advanceTimeBy(CELEBRATION_MS)
        compose.onNodeWithTag("${KIDS_MARK_RIGHT_TAG}0", useUnmergedTree = true).assertIsDisplayed()
        TestShots.take("kids-indicator-right")

        compose.mainClock.autoAdvance = true
        compose.waitForIdle()
        games.tap(1)
        compose.onNodeWithTag("${KIDS_STAR_LIT_TAG}0", useUnmergedTree = true).assertIsDisplayed()
    }

    @Test
    fun groupedCountingShowsTwoGroupsStreakStarsAndTrainRewards() {
        games.progress = Progress(rewards = Reward.entries.toSet())
        val grouped = CountRound(Language.WELSH, "🦕", Words.numbers.take(6), secondThing = "🦆", firstGroup = 3)
        games.show(grouped, driver = aDriver())
        games.assertBigEnough(count = 6)
        listOf(0, 3, 1).forEach(games::tap)
        compose.onNodeWithTag("${KIDS_MARK_RIGHT_TAG}0", useUnmergedTree = true).assertIsDisplayed()
        compose.onNodeWithTag("${KIDS_MARK_RIGHT_TAG}3", useUnmergedTree = true).assertIsDisplayed()
        compose.onNodeWithTag("${KIDS_STAR_LIT_TAG}2", useUnmergedTree = true).assertIsDisplayed()
        TestShots.take("kids-count-grouped-rewards")
    }

    @Test
    fun levelSixFindShowsSixSameCategoryCardsBigEnoughOnAPhone() {
        val six = FindRound(
            Language.WELSH,
            listOf(
                Question(
                    games.picture("dog"),
                    listOf("cat", "cow", "pig", "fox", "bear").map(games::picture),
                    place = 2,
                ),
            ),
            offered = 6,
        )
        games.show(six, driver = aDriver())
        games.assertBigEnough(count = 6)
        TestShots.take("kids-find-level-six")
    }

    @Test
    fun selfieFaceRidesOnTheMapTractorBakeryAndParty() {
        val friends = listOf(Passenger.Ours("🐔", WordId("hen")), Passenger.Ours("🐮", WordId("cow")))
        val unfinishedCake = Cake(layers = 2, candles = 0)
        val journey = Voyage(
            train = Stop.PARTY,
            luggage = Luggage(friends, unfinishedCake),
            stickers = setOf(Stop.PATCH, Stop.BAKERY, Stop.FLIGHT),
        )
        games.progress = Progress(rewards = Reward.entries.toSet())
        games.showTheVoyage(journey, widthDp = 1280, heightDp = 800, driver = aDriver())
        TestShots.take("kids-face-map")

        games.touch("${KIDS_STOP_TAG}patch")
        compose.onNodeWithTag(KIDS_TRACTOR_DRIVER_TAG, useUnmergedTree = true).assertIsDisplayed()
        TestShots.take("kids-face-tractor")
        games.touch(KIDS_HOME_TAG)

        games.touch("${KIDS_STOP_TAG}bakery")
        compose.onNodeWithTag(KIDS_BAKERY_DRIVER_TAG, useUnmergedTree = true).assertIsDisplayed()
        TestShots.take("kids-face-bakery")
        games.touch(KIDS_HOME_TAG)

        games.touch("${KIDS_STOP_TAG}party")
        compose.onNodeWithTag(KIDS_PARTY_DRIVER_TAG, useUnmergedTree = true).assertIsDisplayed()
        TestShots.take("kids-face-party")
    }

    @Test
    fun selfieFaceFliesInTheAeroplaneWithRewards() = games.withAnimations(on = true) {
        val friends = listOf(Passenger.Ours("🐔", WordId("hen")), Passenger.Ours("🐮", WordId("cow")))
        val journey = Voyage(
            train = Stop.FLIGHT,
            luggage = Luggage(friends, Cake(layers = 2, candles = 3)),
            stickers = setOf(Stop.PATCH, Stop.BAKERY),
        )
        games.progress = Progress(rewards = Reward.entries.toSet())
        games.showTheVoyage(journey, widthDp = 1280, heightDp = 800, driver = aDriver())
        compose.mainClock.autoAdvance = false
        compose.onNodeWithTag("${KIDS_STOP_TAG}flight").performTouchInput { click() }
        compose.mainClock.advanceTimeBy(FLIGHT_OPEN_MS)
        compose.onNodeWithTag(KIDS_PLANE_TAG).assertIsDisplayed()
        compose.onNodeWithTag(KIDS_PLANE_DRIVER_TAG, useUnmergedTree = true).assertIsDisplayed()
        TestShots.take("kids-face-plane")
    }

    private companion object {
        const val CELEBRATION_MS = 250L
        const val FLIGHT_OPEN_MS = 3_000L
    }
}
