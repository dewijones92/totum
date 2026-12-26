package com.dewijones92.totum.kids

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import com.dewijones92.totum.ui.TestShots
import com.dewijones92.totum.ui.kids.KIDS_DRIVER_TAG
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class DriverOnThePhoneTest {
    @get:Rule
    val compose = createComposeRule()

    private val games = KidsGamesShown(compose)

    @Test
    fun theDriverIsOnTheFirstScreenAndInTheEngine() {
        games.show(first = null, driver = aDriver())
        compose.onNodeWithTag(KIDS_DRIVER_TAG).assertIsDisplayed()
        compose.onNodeWithContentDescription(MADE_UP_NAME).assertIsDisplayed()
        games.assertBigEnough(count = 4)
        TestShots.take("kids-driver")
    }

    @Test
    fun anAnimalDrivesInARoundOnANarrowPhone() {
        val fox = DriverSeen(Driver("Maximiliana Rose").drawnAs("🦊"))
        games.show(games.listening.copy(heard = listOf(0, 1)), widthDp = 320, heightDp = 600, driver = fox)
        games.assertBigEnough(count = 6)
        TestShots.take("kids-driver-round")
    }

    @Test
    fun sidewaysAndAtTheLargestLettersTheDriverTakesNoRoomFromTheGames() {
        games.show(first = null, widthDp = 800, heightDp = 360, letters = 2f, driver = aDriver())
        games.assertBigEnough(count = 4)
        compose.onNodeWithTag(KIDS_DRIVER_TAG).assertIsDisplayed()
        TestShots.take("kids-driver-sideways")
    }

    @Test
    fun theLongestNameAtTheLargestLettersShrinksAndLeavesTheFaceFree() {
        val long = Driver().named("Wimmowammowummow").photographed()
        assertEquals(Driver.MOST_LETTERS, long.name.length)
        games.show(first = null, letters = 2f, driver = DriverSeen(long, aDriver().photo))
        games.assertBigEnough(count = 4)
        compose.onNodeWithContentDescription(long.name).assertIsDisplayed()
        TestShots.take("kids-driver-longest-name")
    }
}
