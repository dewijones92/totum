package com.dewijones92.totum.kids

import androidx.compose.ui.test.junit4.createComposeRule
import com.dewijones92.totum.kids.mango.Wardrobe
import com.dewijones92.totum.ui.TestShots
import com.dewijones92.totum.ui.kids.KIDS_WORLD_TAG
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class NoFlagLiesOverAPlaceTest {

    @get:Rule
    val compose = createComposeRule()

    private val games = KidsGamesShown(compose)

    private class Held(val wide: Int, val high: Int, vararg val bars: Int)

    private fun nothingIsCovered(vararg all: Held) {
        games.barsDp = 0
        val aCap = Wardrobe().after(Stop.PATCH)
        games.showTheVoyage(Voyage(train = Stop.BRIDGE, wardrobe = aCap), all.first().wide, all.first().high)
        games.touch("${KIDS_WORLD_TAG}valley")
        val covered = all.flatMap { held ->
            held.bars.flatMap { bars ->
                games.barsDp = bars
                games.turn(held.wide, held.high)
                compose.waitForIdle()
                val name = "${held.wide}x${held.high}-bars-$bars"
                if (name in PICTURES) TestShots.take("kids-map-$name")
                games.assertBigEnough(count = 5, games.stops())
                games.assertBigEnough(count = 4, games.flags())
                (games.flagsOverPlaces() + games.signsOnPlaces()).map { "$name: $it" }
            }
        }
        assertEquals(emptyList<String>(), covered)
    }

    @Test
    fun onAPhoneHeldUpright() = nothingIsCovered(
        Held(320, 568, 0, 24),
        Held(320, 600, 0, 24),
        Held(360, 640, 0, 24, 48),
        Held(360, 720, 0, 27, 48),
        Held(360, 800, 0, 24, 48),
        Held(393, 700, 0, 24, 48),
        Held(411, 731, 0, 24, 48),
        Held(480, 800, 0, 24, 48),
    )

    @Test
    fun onAPhoneHeldSideways() = nothingIsCovered(
        Held(568, 320, 0, 24),
        Held(600, 338, 0, 24),
        Held(640, 360, 0, 24, 48),
        Held(700, 340, 0, 24),
        Held(731, 411, 0, 24, 48),
        Held(800, 360, 0, 24, 60),
        Held(840, 480, 0, 24, 48),
        Held(915, 412, 0, 24, 48),
    )

    @Test
    fun onATabletBothWaysUp() = nothingIsCovered(
        Held(960, 600, 0, 24, 48),
        Held(1280, 800, 0, 24, 48),
        Held(600, 960, 0, 24, 48),
        Held(800, 1280, 0, 24, 48),
    )

    private companion object {
        val PICTURES = setOf("360x720-bars-0", "360x720-bars-27", "800x360-bars-0", "800x360-bars-60")
    }
}
