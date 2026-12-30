package com.dewijones92.totum.kids

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import com.dewijones92.totum.ui.TestShots
import com.dewijones92.totum.ui.kids.KIDS_EVENING_TAG
import com.dewijones92.totum.ui.kids.KIDS_FAR_STANDS_TAG
import com.dewijones92.totum.ui.kids.KIDS_HAND_TAG
import com.dewijones92.totum.ui.kids.KIDS_HOME_TAG
import com.dewijones92.totum.ui.kids.KIDS_MET_TAG
import com.dewijones92.totum.ui.kids.KIDS_RIDE_TAG
import com.dewijones92.totum.ui.kids.KIDS_STRAIGHT_THERE_TAG
import com.dewijones92.totum.ui.kids.Pace
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class TheChildDrivesTheTrainTest {

    @get:Rule
    val compose = createComposeRule()

    private val games = KidsGamesShown(compose)
    private val stops = PlaysTheStops(compose, games)

    private fun driving() = games.stillThere(KIDS_RIDE_TAG)

    private fun setsOff(to: Stop, wide: Int = 1280, high: Int = 800, letters: Float = 1f, rides: Int = 0) {
        games.showTheVoyage(stops.at(to).copy(rides = rides), wide, high, letters, rides = true)
        stops.open(to)
        games.until { driving() }
        assertTrue("no ride to $to", driving())
    }

    private fun press(at: Offset = Offset.Unspecified) = compose.onNodeWithTag(KIDS_RIDE_TAG).performTouchInput {
        down(if (at == Offset.Unspecified) center else at)
        advanceEventTime(PRESS_MS)
        up()
    }

    private fun seconds(atMost: Int, each: () -> Unit = {}): Int {
        var passed = 0
        while (driving() && passed < atMost) {
            each()
            compose.mainClock.advanceTimeBy(A_SECOND_MS)
            passed++
        }
        return passed
    }

    @Test
    fun aChildWhoOnlyTapsArrives() = games.withAnimations(on = true) {
        compose.mainClock.autoAdvance = false
        setsOff(Stop.BAKERY)
        val passed = seconds(atMost = 60) { press() }
        assertTrue("it takes $passed seconds", passed in 8..45)
        assertTrue("the train does not arrive", games.stillThere(KIDS_HOME_TAG))
        assertEquals(1, games.voyage.rides)
    }

    @Test
    fun aHandThatStaysArrivesAlsoWithAnotherFingerOnTheGlass() = games.withAnimations(on = true) {
        compose.mainClock.autoAdvance = false
        setsOff(Stop.BAKERY)
        compose.onNodeWithTag(KIDS_RIDE_TAG).performTouchInput {
            down(0, center)
            down(1, center + Offset(60f, 40f))
        }
        var lifted = false
        val passed = seconds(atMost = 60) {
            if (!lifted) compose.onNodeWithTag(KIDS_RIDE_TAG).performTouchInput { up(0) }
            lifted = true
        }
        assertTrue("it takes $passed seconds", passed in 10..45)
    }

    @Test
    fun whoeverOnlyLooksIsShownWhatToDoAndArrivesToo() = games.withAnimations(on = true) {
        compose.mainClock.autoAdvance = false
        games.known = 0
        setsOff(Stop.BAKERY)
        var hands = 0
        val passed = seconds(atMost = 240) { if (games.stillThere(KIDS_HAND_TAG)) hands++ }
        assertFalse("the train waits for ever: $passed seconds", driving())
        assertTrue("no hand shows what to do", hands > 0)
    }

    @Test
    fun theWholeWayWithAnimationsOffAndLargeLettersOnEveryScreen() = games.withAnimations(on = false) {
        listOf(1280 to 800, 360 to 800, 800 to 360).forEachIndexed { screen, (wide, high) ->
            if (screen == 0) {
                setsOff(Stop.BONES, wide, high, letters = 2f, rides = 1)
            } else {
                games.touch(KIDS_HOME_TAG)
                games.turn(wide, high)
                stops.open(Stop.BONES)
                games.until { driving() }
            }
            val touchable = checkNotNull(games.ride).meets.withIndex().filter { it.value.what != OnTheWay.TUNNEL }
            val met = mutableSetOf<Int>()
            var touches = 0
            while (driving() && touches < 12) {
                games.pass(ms = 1_000)
                repeat(3) { nth -> if (games.stillThere("$KIDS_MET_TAG$nth")) met += nth }
                TestShots.take("kids-ride-still-$wide-$touches")
                if (driving()) press()
                compose.waitForIdle()
                touches++
                games.pass(ms = 1_500)
            }
            assertFalse("$touches touches are not enough on $wide", driving())
            assertEquals("not everybody was met on $wide", touchable.map { it.index }.toSet(), met)
        }
    }

    @Test
    fun theLittlePictureGoesStraightThere() = games.withAnimations(on = false) {
        setsOff(Stop.BAKERY, wide = 360)
        games.touch(KIDS_STRAIGHT_THERE_TAG)
        assertFalse(driving())
        assertTrue(games.stillThere(KIDS_HOME_TAG))
    }

    @Test
    fun aSecondTouchOnTheMapNeedsNoRide() = games.withAnimations(on = true) {
        compose.mainClock.autoAdvance = false
        games.showTheVoyage(stops.at(Stop.BAKERY), 1280, 800, rides = true)
        compose.mainClock.advanceTimeBy(A_SECOND_MS)
        stops.open(Stop.BAKERY)
        compose.mainClock.advanceTimeBy(100)
        stops.open(Stop.BAKERY)
        compose.mainClock.advanceTimeBy(A_SECOND_MS)
        assertFalse(driving())
        assertTrue(games.stillThere(KIDS_HOME_TAG))
    }

    @Test
    fun onASlowDeviceTheFarHillsStandStillAndOnAFastOneTheyMove() = games.withAnimations(on = false) {
        setsOff(Stop.BAKERY)
        compose.runOnUiThread { repeat(Pace.STRETCH) { games.pace.took(ms = 12) } }
        compose.waitForIdle()
        assertFalse("a fast device gets the simpler picture", games.stillThere(KIDS_FAR_STANDS_TAG))
        compose.runOnUiThread { repeat(Pace.STRETCH) { games.pace.took(ms = 80) } }
        compose.waitForIdle()
        assertTrue("a slow device keeps the full picture", games.stillThere(KIDS_FAR_STANDS_TAG))
        TestShots.take("kids-ride-simpler-tablet")
        games.touch(KIDS_STRAIGHT_THERE_TAG)
        assertFalse(games.stillThere(KIDS_FAR_STANDS_TAG))
    }

    @Test
    fun theGoodNightComesWhenTheTrainHasArrivedAndNotOnTheWay() = games.withAnimations(on = false) {
        setsOff(Stop.BAKERY)
        games.endsInMs = 0
        var touches = 0
        while (driving() && touches < 12) {
            assertFalse("night falls on the way", games.stillThere(KIDS_EVENING_TAG))
            press()
            compose.waitForIdle()
            games.pass(ms = 1_500)
            touches++
        }
        games.until { games.stillThere(KIDS_EVENING_TAG) }
        assertTrue("no good night after the ride", games.stillThere(KIDS_EVENING_TAG))
        assertEquals("the place is begun after its time", Stop.BAKERY, games.voyage.train)
    }

    private companion object {
        const val A_SECOND_MS = 1_000L
        const val PRESS_MS = 80L
    }
}
