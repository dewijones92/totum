package com.dewijones92.totum.ui.common

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertWidthIsAtLeast
import androidx.compose.ui.test.click
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.dewijones92.totum.theme.TotumTheme
import com.dewijones92.totum.ui.TestShots
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** The icon itself, over a white picture, with Android's animations off. */
@OptIn(ExperimentalTestApi::class)
@RunWith(AndroidJUnit4::class)
class UnlockPeekTest {

    @get:Rule
    val compose = createComposeRule(effectContext = AnimationsOff)

    private val unlocked = mutableListOf<String>()

    @After
    fun tidy() {
        compose.mainClock.autoAdvance = true
    }

    private fun sheet() = compose.onNodeWithTag(LOCKED_SHEET_TAG)
    private fun icon() = compose.onNodeWithTag(UNLOCK_ICON_TAG)
    private fun after(ms: Long) = compose.mainClock.advanceTimeBy(ms)

    private fun show(letters: Float, look: UnlockLook = OVER_A_FILM) {
        compose.setContent {
            TotumTheme {
                CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, letters)) {
                    Box(Modifier.fillMaxSize().background(Color.White)) {
                        val peek = rememberUnlockPeek("test", shows = "the unlock icon")
                        LockedSheet(peek, name = "locked")
                        UnlockIcon(peek, look) { unlocked += it }
                    }
                }
            }
        }
        compose.waitForIdle()
        compose.mainClock.autoAdvance = false
    }

    @Test
    fun withAnimationsOffItComesAndGoesAndAHoldStillTakesThreeSeconds() {
        show(letters = 1f)
        icon().assertDoesNotExist()
        sheet().performTouchInput { click(topLeft) }
        after(A_FEW_FRAMES_MS)
        icon().assertIsDisplayed().assertWidthIsAtLeast(48.dp).assertHeightIsAtLeast(48.dp)
        TestShots.take("unlock-icon-on-white", withoutToasts = true)

        icon().performTouchInput { down(center) }
        after(NOT_QUITE_THE_HOLD_MS)
        assertEquals("a hold of less than 3 seconds unlocked", emptyList<String>(), unlocked)
        after(UNLOCK_HOLD_MS - NOT_QUITE_THE_HOLD_MS + A_FEW_FRAMES_MS)
        assertEquals(1, unlocked.size)
        icon().performTouchInput { up() }

        after(UNLOCK_STAYS_MS + A_FEW_FRAMES_MS)
        icon().assertDoesNotExist()
    }

    @Test
    fun theQuietIconIsSeenOnWhiteAndHasNoWordsUntilItIsTouched() {
        show(letters = 1f, OVER_A_FILM.copy(quiet = true))
        sheet().performTouchInput { click(topLeft) }
        after(A_FEW_FRAMES_MS)
        icon().assertIsDisplayed()
        compose.onNodeWithTag(UNLOCK_WORDS_TAG, useUnmergedTree = true).assertDoesNotExist()
        TestShots.take("unlock-icon-quiet-on-white", withoutToasts = true)
    }

    @Test
    fun atTheLargestLettersTheWordsWrapBesideTheIcon() {
        show(letters = 2f)
        sheet().performTouchInput { click(topLeft) }
        after(A_FEW_FRAMES_MS)
        icon().assertIsDisplayed()
        val words = compose.onNodeWithTag(UNLOCK_WORDS_TAG, useUnmergedTree = true)
        words.assertIsDisplayed()
        val end = words.fetchSemanticsNode().boundsInRoot.right
        val start = icon().fetchSemanticsNode().boundsInRoot.left
        assertEquals("the words lie over the icon", true, end <= start)
        TestShots.take("unlock-icon-largest-letters", withoutToasts = true)
    }

    private object AnimationsOff : MotionDurationScale {
        override val scaleFactor: Float = 0f
    }

    private companion object {
        const val A_FEW_FRAMES_MS = 200L
        const val NOT_QUITE_THE_HOLD_MS = 2_500L
    }
}
