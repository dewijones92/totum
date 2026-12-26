package com.dewijones92.totum.kids

import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import android.view.FrameMetrics
import android.view.Window
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.click
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import com.dewijones92.totum.diagnostics.quick.findActivity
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
import java.util.concurrent.CopyOnWriteArrayList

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
        assertEquals("the last thing found is worn", setOf(Treasure.BAKERS_HAT), games.voyage.wardrobe.worn)
        touch(Treasure.DRIVERS_CAP)
        assertEquals(setOf(Treasure.DRIVERS_CAP), games.voyage.wardrobe.worn)
        TestShots.take("kids-mango-cap-tablet")
        touch(Treasure.DRIVERS_CAP)
        assertEquals(emptySet<Treasure>(), games.voyage.wardrobe.worn)
        touch(Treasure.CROWN)
        assertEquals("a thing that is not there yet", twoHats.box, games.voyage.wardrobe.box)
        assertEquals("a thing that is not there yet", emptySet<Treasure>(), games.voyage.wardrobe.worn)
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

    @Test
    fun aPictureWithMangoIsDrawnInTime() = games.withAnimations(on = true) {
        compose.mainClock.autoAdvance = false
        games.showTheVoyage(Voyage(wardrobe = twoHats), widthDp = 1280, heightDp = 800)
        compose.mainClock.advanceTimeBy(SHOWN_MS)
        games.touch(KIDS_BOX_TAG)
        compose.mainClock.advanceTimeBy(SHOWN_MS)
        compose.onNodeWithTag(KIDS_MANGO_TAG).assertIsDisplayed()
        val window = checkNotNull(games.view?.context?.findActivity()?.window)
        val drawn = CopyOnWriteArrayList<Long>()
        val whole = CopyOnWriteArrayList<Long>()
        val listener = Window.OnFrameMetricsAvailableListener { _, metrics, _ ->
            drawn += metrics.getMetric(FrameMetrics.DRAW_DURATION)
            whole += metrics.getMetric(FrameMetrics.TOTAL_DURATION)
        }
        compose.runOnUiThread {
            window.addOnFrameMetricsAvailableListener(listener, Handler(Looper.getMainLooper()))
        }
        repeat(PICTURES) {
            compose.mainClock.advanceTimeByFrame()
            SystemClock.sleep(BETWEEN_MS)
        }
        compose.runOnUiThread { window.removeOnFrameMetricsAvailableListener(listener) }
        assertTrue("only ${drawn.size} pictures were drawn", drawn.size >= PICTURES / 3)
        Log.i("KidsMango", "${drawn.size} pictures: drawing ${told(drawn)}, the whole picture ${told(whole)}")
        assertTrue("drawing took ${told(drawn)}", drawn.sorted()[drawn.size / 2] < IN_TIME_NS)
    }

    private fun told(took: List<Long>): String {
        val sorted = took.sorted()
        fun us(place: Int) = sorted[place] / NS_IN_A_US
        return "${us(sorted.size / 2)} us in the middle, ${us(sorted.size * 9 / 10)} us at nine in ten"
    }

    private companion object {
        const val PICTURES = 240
        const val SHOWN_MS = 500L
        const val BETWEEN_MS = 16L
        const val IN_TIME_NS = 16_000_000L
        const val NS_IN_A_US = 1_000L
    }
}
