package com.dewijones92.totum.kids

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.click
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import com.dewijones92.totum.kids.mango.Treasure
import com.dewijones92.totum.kids.mango.Wardrobe
import com.dewijones92.totum.ui.TestShots
import com.dewijones92.totum.ui.kids.KIDS_BOX_TAG
import com.dewijones92.totum.ui.kids.KIDS_HOME_TAG
import com.dewijones92.totum.ui.kids.KIDS_MANGO_TAG
import com.dewijones92.totum.ui.kids.KIDS_MAP_TAG
import com.dewijones92.totum.ui.kids.KIDS_THING_TAG
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class KidsMangoTest {

    @get:Rule
    val compose = createComposeRule()

    private val games = KidsGamesShown(compose)
    private val twoHats = Wardrobe().after(Stop.PATCH, ride = 0).after(Stop.BAKERY, ride = 0)

    private fun touch(treasure: Treasure) = games.touch("$KIDS_THING_TAG${treasure.name.lowercase()}")

    @Test
    fun thereIsNoBoxBeforeTheFirstThing() {
        games.showTheVoyage(Voyage())
        compose.onNodeWithTag(KIDS_BOX_TAG).assertDoesNotExist()
    }

    @Test
    fun aThingIsPutOnAndTakenOffAndTheBoxKeepsIt() {
        games.showTheVoyage(Voyage(train = Stop.FLIGHT, wardrobe = twoHats), widthDp = 1280, heightDp = 800)
        TestShots.take("kids-mango-map-tablet")
        games.touch(KIDS_BOX_TAG)
        games.assertBigEnough(count = Treasure.entries.size, games.things())
        TestShots.take("kids-mango-box-tablet")
        touch(Treasure.DRIVERS_CAP)
        assertEquals(setOf(Treasure.DRIVERS_CAP), games.voyage.wardrobe.worn)
        TestShots.take("kids-mango-cap-tablet")
        touch(Treasure.DRIVERS_CAP)
        assertEquals(emptySet<Treasure>(), games.voyage.wardrobe.worn)
        touch(Treasure.CROWN)
        assertEquals("a thing that is not there yet", twoHats.box, games.voyage.wardrobe.box)
        games.touch(KIDS_HOME_TAG)
        compose.onNodeWithTag(KIDS_MAP_TAG).assertIsDisplayed()
    }

    @Test
    fun theBoxOnAPhoneBothWaysUp() {
        games.showTheVoyage(Voyage(train = Stop.FLIGHT, wardrobe = twoHats), letters = 2f)
        games.touch(KIDS_BOX_TAG)
        games.assertBigEnough(count = Treasure.entries.size, games.things())
        TestShots.take("kids-mango-box")
        games.turn(widthDp = 800, heightDp = 360)
        compose.waitForIdle()
        games.assertBigEnough(count = Treasure.entries.size, games.things())
        TestShots.take("kids-mango-box-sideways")
    }

    @Test
    fun aTickleMakesMangoGiggle() {
        games.showTheVoyage(Voyage(wardrobe = twoHats), widthDp = 1280, heightDp = 800)
        games.touch(KIDS_BOX_TAG)
        val before = games.voice.squeaks
        val mango = compose.onNodeWithTag(KIDS_MANGO_TAG)
        mango.performTouchInput { click(Offset(width * 0.4f, height * 0.75f)) }
        compose.waitForIdle()
        assertTrue("no giggle", games.voice.squeaks > before)
        TestShots.take("kids-mango-giggles")
    }
}
