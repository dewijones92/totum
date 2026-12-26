package com.dewijones92.totum.ui

import android.app.UiAutomation
import android.content.res.Configuration
import android.net.Uri
import androidx.activity.compose.setContent
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.test.platform.app.InstrumentationRegistry
import com.dewijones92.totum.MainActivity
import com.dewijones92.totum.R
import com.dewijones92.totum.di.fake.FakeAppContainer
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.MediaKind
import com.dewijones92.totum.playback.PlaybackController
import com.dewijones92.totum.playback.PlaybackState
import com.dewijones92.totum.playback.fake.FakePlaybackController
import com.dewijones92.totum.support.WatchedPlayer
import com.dewijones92.totum.theme.TotumTheme
import com.dewijones92.totum.ui.search.SearchRequests
import kotlinx.coroutines.cancel
import org.junit.After
import org.junit.Rule
import org.junit.Test
import java.io.File

/**
 * An external search must be what the person sees when it arrives — the
 * shell's own full-screen surfaces sit above the search overlay, so the
 * shell hands the stage over, and handing it back must not resurrect them.
 * Modelled on RotationOpensTheVideoFromTheShellTest's harness.
 */
class ExternalSearchTakesTheStageTest {
    @get:Rule
    val composeTestRule = createAndroidComposeRule<MainActivity>()

    private val fake = FakePlaybackController()
    private lateinit var watched: WatchedPlayer
    private lateinit var container: FakeAppContainer

    private fun text(id: Int): String =
        InstrumentationRegistry.getInstrumentation().targetContext.getString(id)

    private fun start() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val clip = File(instrumentation.targetContext.cacheDir, "external-search-clip.mp4")
        instrumentation.context.assets.open("clip.mp4").use { input -> clip.outputStream().use(input::copyTo) }
        composeTestRule.runOnUiThread {
            watched = WatchedPlayer(ExoPlayer.Builder(composeTestRule.activity).build())
            watched.player.apply {
                setMediaItem(MediaItem.fromUri(Uri.fromFile(clip)))
                repeatMode = Player.REPEAT_MODE_ALL
                prepare()
                play()
            }
            val controller = object : PlaybackController by fake {
                override val player: Player get() = watched.player
            }
            container = FakeAppContainer(playbackController = controller)
            fake.emitState(
                PlaybackState(
                    itemId = MediaItemId("external-search-clip"),
                    title = "A video",
                    artist = "Totum",
                    artworkUrl = null,
                    kind = MediaKind.VIDEO,
                    isPlaying = true,
                    positionMs = 0,
                    durationMs = 90_000,
                    speed = 1f,
                    hasVideo = true,
                ),
            )
            composeTestRule.activity.setContent { TotumTheme { AppShell(container, askForNotifications = {}) } }
        }
        rotate(UiAutomation.ROTATION_FREEZE_0, Configuration.ORIENTATION_PORTRAIT)
    }

    private fun rotate(requested: Int, expected: Int) {
        InstrumentationRegistry.getInstrumentation().uiAutomation.setRotation(requested)
        composeTestRule.waitUntil(ROTATION_TIMEOUT_MS) {
            composeTestRule.activity.resources.configuration.orientation == expected
        }
        composeTestRule.waitForIdle()
    }

    @Test
    fun anExternalSearchTakesTheStageFromTheLandscapePlayer_andClosingItDoesNotBringThePlayerBack() {
        start()
        rotate(UiAutomation.ROTATION_FREEZE_90, Configuration.ORIENTATION_LANDSCAPE)
        // The shell's own landscape rule has opened the full player.
        composeTestRule.onNodeWithContentDescription("Exit fullscreen").assertIsDisplayed()

        composeTestRule.runOnUiThread { SearchRequests.request("the grumbark", via = "test") }
        composeTestRule.waitForIdle()

        // The search that was asked for is what shows; the player has left.
        composeTestRule.onNodeWithContentDescription("Exit fullscreen").assertDoesNotExist()
        composeTestRule.onAllNodesWithText(text(R.string.destination_search)).onFirst().assertIsDisplayed()

        // Closing search hands the stage back to the tab, not to the player.
        composeTestRule.runOnUiThread { composeTestRule.activity.onBackPressedDispatcher.onBackPressed() }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithContentDescription("Exit fullscreen").assertDoesNotExist()
    }

    @After
    fun tearDown() {
        SearchRequests.consumed()
        if (::watched.isInitialized) watched.release()
        composeTestRule.runOnUiThread { if (::container.isInitialized) container.applicationScope.cancel() }
        InstrumentationRegistry.getInstrumentation().uiAutomation.setRotation(UiAutomation.ROTATION_UNFREEZE)
        if (::watched.isInitialized) watched.assertNoError()
    }

    private companion object {
        const val ROTATION_TIMEOUT_MS = 15_000L
    }
}
