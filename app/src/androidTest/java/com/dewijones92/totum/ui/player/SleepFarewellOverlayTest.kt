package com.dewijones92.totum.ui.player

import android.view.View
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.dewijones92.totum.R
import com.dewijones92.totum.di.fake.FakeAppContainer
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.playback.PlaybackState
import com.dewijones92.totum.playback.SleepTimer
import com.dewijones92.totum.playback.fake.FakePlaybackController
import com.dewijones92.totum.theme.TotumTheme
import com.dewijones92.totum.ui.TestShots
import com.dewijones92.totum.ui.mainThreadScope
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class SleepFarewellOverlayTest {

    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun goodbyeScreenShowsBigLettersReleasesKeepScreenOnAndDismissesOnTap() {
        var visible by mutableStateOf(false)
        var dismissed = false
        var rootView: View? = null

        compose.setContent {
            TotumTheme {
                rootView = LocalView.current
                Box(Modifier.fillMaxSize()) {
                    SleepFarewellOverlay(
                        visible = visible,
                        onDismiss = {
                            dismissed = true
                            visible = false
                        },
                    )
                }
            }
        }
        compose.waitForIdle()
        compose.runOnUiThread { requireNotNull(rootView).keepScreenOn = true }
        assertTrue(requireNotNull(rootView).keepScreenOn)

        compose.runOnUiThread { visible = true }
        compose.waitForIdle()
        compose.onNodeWithTag(SLEEP_FAREWELL_TAG).assertIsDisplayed()
        compose.onNodeWithText(compose.activity.getString(R.string.sleep_farewell_title)).assertIsDisplayed()
        compose.onNodeWithText(compose.activity.getString(R.string.sleep_farewell_goodbye)).assertIsDisplayed()
        compose.onNodeWithText(compose.activity.getString(R.string.sleep_farewell_detail)).assertIsDisplayed()
        assertFalse(requireNotNull(rootView).keepScreenOn)
        TestShots.take("sleep-timer-goodbye", withoutToasts = true)

        compose.onNodeWithTag(SLEEP_FAREWELL_TAG).performClick()
        compose.waitForIdle()
        assertTrue(dismissed)
        compose.onAllNodesWithTag(SLEEP_FAREWELL_TAG).assertCountEquals(0)
    }

    @Test
    fun hostShowsWhenSleepTimerFiresAndDismissesWhenPlaybackStarts() {
        val controller = FakePlaybackController()
        val scope = mainThreadScope()
        val container = FakeAppContainer(
            applicationScope = scope,
            playbackController = controller,
            sleepTimer = SleepTimer(controller, scope),
        )
        val item = PlaybackState(
            itemId = MediaItemId("ep-night"),
            title = "Evening Story",
            artist = null,
            artworkUrl = null,
            isPlaying = false,
            positionMs = 0,
            durationMs = 120_000,
            speed = 1f,
            wantsToPlay = false,
        )
        controller.emitState(item)

        compose.setContent {
            TotumTheme {
                Box(Modifier.fillMaxSize()) {
                    SleepFarewellHost(container, onTimedOut = {})
                }
            }
        }
        compose.waitForIdle()
        compose.onAllNodesWithTag(SLEEP_FAREWELL_TAG).assertCountEquals(0)

        compose.runOnUiThread {
            container.sleepTimer.stopAfterCurrentItem()
            container.sleepTimer.firesAfter(MediaItemId("ep-night"))
        }
        compose.waitUntil(WAIT_MS) {
            compose.onAllNodesWithTag(SLEEP_FAREWELL_TAG).fetchSemanticsNodes().size == 1
        }
        compose.onNodeWithTag(SLEEP_FAREWELL_TAG).assertIsDisplayed()

        compose.runOnUiThread {
            controller.emitState(item.copy(isPlaying = true, wantsToPlay = true))
        }
        compose.waitUntil(WAIT_MS) {
            compose.onAllNodesWithTag(SLEEP_FAREWELL_TAG).fetchSemanticsNodes().isEmpty()
        }
    }

    private companion object {
        const val WAIT_MS = 5_000L
    }
}
