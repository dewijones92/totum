package com.dewijones92.totum.kids

import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import com.dewijones92.totum.di.fake.FakeAppContainer
import com.dewijones92.totum.kids.mango.Wardrobe
import com.dewijones92.totum.theme.KidsCap
import com.dewijones92.totum.theme.TotumTheme
import com.dewijones92.totum.ui.TestShots
import com.dewijones92.totum.ui.library.KIDS_CORNER_TILE_TAG
import com.dewijones92.totum.ui.library.KidsCornerTile
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class TheCardInLibraryShowsWhatMangoWearsTest {

    @get:Rule
    val compose = createComposeRule()

    private fun ofTheCap(): Int {
        val seen = compose.onNodeWithTag(KIDS_CORNER_TILE_TAG).captureToImage().toPixelMap()
        return (0 until seen.height).sumOf { y -> (0 until seen.width).count { x -> seen[x, y] == KidsCap[0] } }
    }

    @Test
    fun aCapFoundInTheGamesIsOnTheCardThatWasThereBefore() {
        val corner = FakeAppContainer().kidsCorner
        compose.setContent { TotumTheme(darkTheme = false) { KidsCornerTile(corner, onOpen = {}) } }
        compose.waitUntil(WITHIN_MS) { corner.journey.value != null }
        compose.waitForIdle()
        assertEquals("something else on the card has the colour of the cap", 0, ofTheCap())
        compose.runOnIdle { corner.keep(Voyage(wardrobe = Wardrobe().after(Stop.PATCH, ride = 0))) }
        compose.waitForIdle()
        TestShots.take("library-mango-with-a-cap")
        assertTrue("the card still shows Mango without the cap", ofTheCap() > A_CAP)
    }

    private companion object {
        const val WITHIN_MS = 5_000L
        const val A_CAP = 40
    }
}
