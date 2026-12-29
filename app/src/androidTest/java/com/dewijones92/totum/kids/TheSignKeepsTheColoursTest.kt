package com.dewijones92.totum.kids

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PixelMap
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.unit.toSize
import com.dewijones92.totum.theme.KidsPaints
import com.dewijones92.totum.ui.TestShots
import com.dewijones92.totum.ui.kids.KIDS_GLOW_TAG
import com.dewijones92.totum.ui.kids.KIDS_HAND_TAG
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class TheSignKeepsTheColoursTest {

    @get:Rule
    val compose = createComposeRule()

    private val games = KidsGamesShown(compose)
    private val stops = PlaysTheStops(compose, games)

    private fun seen(): PixelMap = compose.onRoot().captureToImage().toPixelMap()

    private fun ring(): Rect = games.shown(KIDS_GLOW_TAG).single().let { Rect(it.positionInRoot, it.size.toSize()) }

    private fun under(ring: Rect, seen: PixelMap): List<Color> {
        val round = ring.minDimension * INSIDE
        val span = -round.toInt()..round.toInt()
        return span.flatMap { x -> span.map { y -> Offset(x.toFloat(), y.toFloat()) } }
            .filter { it.getDistance() < round }
            .map { ring.center + it }
            .filter { it.x < seen.width && it.y < seen.height && it.x >= 0 && it.y >= 0 }
            .map { seen[it.x.toInt(), it.y.toInt()] }
    }

    private fun unchanged(stop: Stop, comesTo: () -> Unit = {}): List<Color> {
        games.showTheVoyage(stops.at(stop), widthDp = 1280, heightDp = 800)
        stops.open(stop)
        comesTo()
        games.pass(ms = 1_000)
        assertTrue("the sign is there already", !games.stillThere(KIDS_GLOW_TAG))
        val before = seen()
        games.until { games.stillThere(KIDS_GLOW_TAG) }
        assertTrue("the hand lies over it", !games.stillThere(KIDS_HAND_TAG))
        TestShots.take("kids-sign-${stop.name.lowercase()}")
        val ring = ring()
        val with = under(ring, seen())
        assertEquals("the sign changes the colours of $stop", under(ring, before), with)
        return with
    }

    @Test
    fun theRedPotStaysRed() = games.withAnimations(on = false) {
        val under = unchanged(Stop.PAINTS) {
            if (stops.market.wanted() == Mixed.GREEN) stops.market.mix()
        }
        assertTrue("it is not the red pot", under.count { it == KidsPaints.first() } > under.size / 10)
    }

    @Test
    fun aDarkThingStaysDark() = games.withAnimations(on = false) {
        val under = unchanged(Stop.GUITAR)
        assertTrue("nothing here is dark", under.count { it.luminance() < DARK } > under.size / 4)
    }

    @Test
    fun aPaleThingStaysPale() = games.withAnimations(on = false) {
        val under = unchanged(Stop.PIANO)
        assertTrue("nothing here is pale", under.count { it.luminance() > PALE } > under.size / 4)
    }

    private companion object {
        const val INSIDE = 0.36f
        const val DARK = 0.1f
        const val PALE = 0.7f
    }
}
