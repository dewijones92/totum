package com.dewijones92.totum.kids

import androidx.compose.ui.test.junit4.createComposeRule
import com.dewijones92.totum.ui.TestShots
import com.dewijones92.totum.ui.kids.KIDS_STAR_TAG
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.Parameterized

@RunWith(Parameterized::class)
class NoStarLiesOnAnotherTest(private val wide: Int, private val high: Int, private val ride: Int) {

    @get:Rule
    val compose = createComposeRule()

    private val games = KidsGamesShown(compose)
    private val stops = PlaysTheStops(compose, games)

    @Test
    fun everyPairOfStarsIsFarEnoughApart() {
        games.progress = Language.entries.fold(Progress()) { all, language ->
            all.set(Skill.of(Game.COUNT, language), Step.SIXTH)
        }
        games.barsDp = BARS
        games.showTheVoyage(stops.at(Stop.STARS).copy(ride = ride), widthDp = wide, heightDp = high)
        stops.open(Stop.STARS)
        TestShots.take("kids-stars-$ride-all-$wide")
        val stars = games.shown(KIDS_STAR_TAG).map { it.boundsInRoot }
        assertEquals("not every star is there", ALL_STARS, stars.size)
        stars.forEachIndexed { nth, star ->
            stars.drop(nth + 1).forEachIndexed { later, other ->
                val apart = (star.center - other.center).getDistance()
                val names = "${nth + 1} and ${nth + later + 2}"
                assertTrue("stars $names are $apart px apart and ${star.width} px wide", apart >= star.width)
            }
        }
    }

    companion object {
        private const val ALL_STARS = 6
        private const val BARS = 24
        private val SCREENS = listOf(1280 to 800, 360 to 800, 800 to 360)
        private val RIDES = 0..2

        @JvmStatic
        @Parameterized.Parameters(name = "{0}x{1} picture {2}")
        fun screens() = SCREENS.flatMap { (wide, high) -> RIDES.map { arrayOf(wide, high, it) } }
    }
}
