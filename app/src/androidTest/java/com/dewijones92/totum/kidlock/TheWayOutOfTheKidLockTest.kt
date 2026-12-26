package com.dewijones92.totum.kidlock

import androidx.activity.ComponentActivity
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.click
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.dewijones92.totum.R
import com.dewijones92.totum.playback.fake.FakePlaybackController
import com.dewijones92.totum.theme.TotumTheme
import com.dewijones92.totum.ui.TestShots
import com.dewijones92.totum.ui.common.UNLOCK_ICON_TAG
import com.dewijones92.totum.ui.common.UNLOCK_STAYS_MS
import com.dewijones92.totum.ui.common.UNLOCK_WORDS_TAG
import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class TheWayOutOfTheKidLockTest {

    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val lock = KidLock()

    @Before
    fun lockOverAVideo() {
        lock.lock("test")
        compose.setContent { TotumTheme { KidLockedStage(FakePlaybackController(), lock) } }
        compose.waitForIdle()
        compose.mainClock.autoAdvance = false
    }

    @After
    fun tidy() {
        compose.mainClock.autoAdvance = true
    }

    private fun stage() = compose.onNodeWithTag(KID_LOCK_STAGE_TAG)
    private fun icon() = compose.onNodeWithTag(UNLOCK_ICON_TAG)
    private fun words() = compose.onNodeWithTag(UNLOCK_WORDS_TAG, useUnmergedTree = true)
    private fun badge() = compose.onNodeWithTag(KID_MODE_BADGE_TAG, useUnmergedTree = true)
    private fun slider() = compose.onNodeWithTag(KID_MODE_BRIGHTNESS_TAG)
    private fun after(ms: Long) = compose.mainClock.advanceTimeBy(ms)
    private fun text(id: Int, vararg args: Any) = compose.activity.getString(id, *args)
    private fun brightness() = compose.activity.window.attributes.screenBrightness

    private fun touchThePicture() {
        stage().performTouchInput { click(Offset(width * EMPTY_SPOT_X, height * EMPTY_SPOT_Y)) }
        after(FADED_MS)
    }

    private fun nothingIsOverThePicture() {
        icon().assertDoesNotExist()
        words().assertDoesNotExist()
        badge().assertDoesNotExist()
    }

    @Test
    fun notPinnedATouchBringsTheIconBesideTheBadgeAndAHoldOnItLeaves() {
        nothingIsOverThePicture()
        TestShots.take("kid-lock-at-rest", withoutToasts = true)

        touchThePicture()
        icon().assertIsDisplayed()
        words().assertTextEquals(text(R.string.unlock_hint))
        badge().assertIsDisplayed()
        TestShots.take("kid-lock-icon", withoutToasts = true)

        icon().performClick()
        after(A_FEW_FRAMES_MS)
        words().assertTextEquals(text(R.string.unlock_keep_holding))
        assertTrue("a tap on the icon unlocked", lock.locked.value)

        after(UNLOCK_STAYS_MS + FADED_MS)
        nothingIsOverThePicture()

        touchThePicture()
        icon().performTouchInput { down(center) }
        after(HALF_THE_HOLD_MS)
        words().assertTextEquals(text(R.string.unlock_holding, 2))
        TestShots.take("kid-lock-hold", withoutToasts = true)
        assertTrue("half a hold unlocked", lock.locked.value)
        after(PAST_THE_HOLD_MS - HALF_THE_HOLD_MS)
        assertFalse("a 3-second hold on the icon did not unlock", lock.locked.value)
        stage().performTouchInput { up() }
    }

    @Test
    fun aHandThatRestsOnThePictureDoesNotKeepAnotherFingerFromLeaving() {
        stage().performTouchInput {
            down(0, Offset(width * EMPTY_SPOT_X, height * EMPTY_SPOT_Y))
            down(1, Offset(width * EMPTY_SPOT_X, height * BESIDE_THE_EMPTY_SPOT_Y))
        }
        after(FADED_MS)
        val middle = icon().fetchSemanticsNode().boundsInRoot.center
        val onTheStage = middle - stage().fetchSemanticsNode().boundsInRoot.topLeft
        stage().performTouchInput { down(2, onTheStage) }
        after(PAST_THE_HOLD_MS)
        assertFalse("a resting hand kept another finger from leaving", lock.locked.value)
        stage().performTouchInput {
            up(2)
            up(1)
            up(0)
        }
    }

    @Test
    fun theOldCornerDoesNothing() {
        stage().performTouchInput { down(Offset(width * CORNER_X, height * CORNER_Y)) }
        after(PAST_THE_HOLD_MS)
        stage().performTouchInput { up() }
        after(A_FEW_FRAMES_MS)
        assertTrue("the unmarked corner still unlocks", lock.locked.value)
    }

    @Test
    fun pinnedByAndroidThereIsNoIconAndTheBadgeAndTheBrightnessStillWork() {
        lock.systemPinned(true, "test")
        after(A_FEW_FRAMES_MS)

        touchThePicture()
        badge().assertIsDisplayed()
        icon().assertDoesNotExist()
        words().assertDoesNotExist()
        TestShots.take("kid-lock-pinned", withoutToasts = true)

        slider().performTouchInput { click(centerLeft + Offset(width * DARK, 0f)) }
        after(A_FEW_FRAMES_MS)
        val dark = brightness()
        slider().performTouchInput { click(centerLeft + Offset(width * BRIGHT, 0f)) }
        after(A_FEW_FRAMES_MS)
        assertTrue("the slider went from $dark to ${brightness()}", dark >= 0f && brightness() > dark)

        after(UNLOCK_STAYS_MS + FADED_MS)
        nothingIsOverThePicture()
        assertTrue(lock.locked.value)
    }

    private companion object {
        const val EMPTY_SPOT_X = 0.05f
        const val EMPTY_SPOT_Y = 0.5f
        const val BESIDE_THE_EMPTY_SPOT_Y = 0.6f
        const val CORNER_X = 0.03f
        const val CORNER_Y = 0.05f
        const val DARK = 0.25f
        const val BRIGHT = 0.75f
        const val A_FEW_FRAMES_MS = 100L
        const val FADED_MS = 1_000L
        const val HALF_THE_HOLD_MS = 1_500L
        const val PAST_THE_HOLD_MS = 3_600L
    }
}
