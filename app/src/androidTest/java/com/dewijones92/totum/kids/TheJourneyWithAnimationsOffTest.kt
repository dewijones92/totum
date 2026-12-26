package com.dewijones92.totum.kids

import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import com.dewijones92.totum.ui.kids.KIDS_BOWL_TAG
import com.dewijones92.totum.ui.kids.KIDS_EGG_TAG
import com.dewijones92.totum.ui.kids.KIDS_STOP_TAG
import com.dewijones92.totum.ui.kids.KIDS_TRAY_TAG
import org.junit.Rule
import org.junit.Test

@OptIn(ExperimentalTestApi::class)
class TheJourneyWithAnimationsOffTest {

    @get:Rule
    val compose = createComposeRule(effectContext = AnimationsOff)

    private val games = KidsGamesShown(compose)

    @Test
    fun theSpoonStirsByItselfWhenNobodyDoes() = games.withAnimations(on = false) {
        games.showTheVoyage(Voyage(train = Stop.BAKERY))
        games.touch("${KIDS_STOP_TAG}bakery")
        repeat(Baking.MOST_EGGS) { games.touch("$KIDS_EGG_TAG$it") }
        compose.mainClock.autoAdvance = false
        compose.onNodeWithTag(KIDS_BOWL_TAG).assertIsDisplayed()
        compose.mainClock.advanceTimeBy(LONG_ENOUGH_MS)
        compose.onNodeWithTag(KIDS_BOWL_TAG).assertDoesNotExist()
        compose.onNodeWithTag(KIDS_TRAY_TAG).assertIsDisplayed()
    }

    private object AnimationsOff : MotionDurationScale {
        override val scaleFactor: Float = 0f
    }

    private companion object {
        const val LONG_ENOUGH_MS = 30_000L
    }
}
