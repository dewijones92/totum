package com.dewijones92.totum.kids

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.click
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import com.dewijones92.totum.ui.TestShots
import com.dewijones92.totum.ui.kids.KIDS_CANDLES_TAG
import com.dewijones92.totum.ui.kids.KIDS_CASE_TAG
import com.dewijones92.totum.ui.kids.KIDS_GUITAR_TAG
import com.dewijones92.totum.ui.kids.KIDS_KEY_TAG
import com.dewijones92.totum.ui.kids.KIDS_SKY_TAG
import com.dewijones92.totum.ui.kids.KIDS_STOP_TAG
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class KidsAirportAndBandTest {

    @get:Rule
    val compose = createComposeRule()

    private val games = KidsGamesShown(compose)
    private val friends = listOf(Passenger.Ours("🐔", WordId("hen")), Passenger.Ours("🐮", WordId("cow")))
    private val packed = Voyage(train = Stop.FLIGHT, luggage = Luggage(friends, Cake(layers = 2, candles = 3)))

    private fun open(stop: Stop) = games.touch("$KIDS_STOP_TAG${stop.name.lowercase()}")

    private fun carry(tag: String, byX: Float, byY: Float) {
        compose.onNodeWithTag(tag).performTouchInput {
            down(center)
            repeat(10) { moveBy(Offset(width * byX / 10, height * byY / 10)) }
            up()
        }
        compose.waitForIdle()
    }

    @Test
    fun aCaseRollsBackFromAnotherShapeAndStaysInItsOwn() {
        games.showTheVoyage(packed, widthDp = 1280, heightDp = 800)
        open(Stop.FLIGHT)
        TestShots.take("kids-airport-tablet")
        val round = "${KIDS_CASE_TAG}round"
        carry(round, byX = 0f, byY = -1.4f)
        compose.onNodeWithTag(round).assertIsDisplayed()
        carry(round, byX = 2f, byY = -1.4f)
        compose.onNodeWithTag(round).assertDoesNotExist()
        TestShots.take("kids-airport-one-in")
    }

    @Test
    fun theAirportOnAPhoneWithTheMostCases() {
        games.showTheVoyage(packed.copy(ride = 1), letters = 2f)
        open(Stop.FLIGHT)
        TestShots.take("kids-airport")
        games.turn(widthDp = 800, heightDp = 360)
        compose.waitForIdle()
        TestShots.take("kids-airport-sideways")
    }

    @Test
    fun aFingerFliesThePlaneAndTheCloudsSound() = games.withAnimations(on = true) {
        games.showTheVoyage(packed)
        compose.mainClock.autoAdvance = false
        compose.onNodeWithTag("${KIDS_STOP_TAG}flight").performTouchInput { click() }
        compose.mainClock.advanceTimeBy(3_000)
        games.loadThePlane { compose.mainClock.advanceTimeBy(500) }
        compose.mainClock.advanceTimeBy(2_000)
        val before = games.voice.squeaks
        compose.onNodeWithTag(KIDS_SKY_TAG).performTouchInput { down(Offset(width / 2f, height * 0.4f)) }
        compose.mainClock.advanceTimeBy(9_000)
        TestShots.take("kids-flight-by-hand")
        compose.onNodeWithTag(KIDS_SKY_TAG).performTouchInput { up() }
        assertTrue("no cloud sounded", games.voice.squeaks > before)
    }

    @Test
    fun theBandPlaysTheTuneAndThenTheCandlesCome() {
        games.showTheVoyage(packed.copy(train = Stop.PARTY), widthDp = 1280, heightDp = 800)
        open(Stop.PARTY)
        TestShots.take("kids-band-tablet")
        val before = games.voice.squeaks
        val tune = Tune.of(ride = 0).keys
        games.touch(KIDS_GUITAR_TAG)
        tune.forEach { games.touch("$KIDS_KEY_TAG${it.name.lowercase()}") }
        assertEquals(tune.size + 1, games.voice.squeaks - before)
        games.pass(ms = 3_000)
        compose.onNodeWithTag(KIDS_CANDLES_TAG).assertIsDisplayed()
    }

    @Test
    fun theBandOnAPhoneBothWaysUp() {
        games.showTheVoyage(packed.copy(train = Stop.PARTY), letters = 2f)
        open(Stop.PARTY)
        TestShots.take("kids-band")
        games.turn(widthDp = 800, heightDp = 360)
        compose.waitForIdle()
        TestShots.take("kids-band-sideways")
    }
}
