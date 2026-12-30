package com.dewijones92.totum.ui

import android.content.Intent
import androidx.activity.ComponentActivity
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.dewijones92.totum.R
import com.dewijones92.totum.SharedLink
import com.dewijones92.totum.common.HttpUrl
import com.dewijones92.totum.data.channel.ChannelRepository
import com.dewijones92.totum.data.channel.ChannelVideosResult
import com.dewijones92.totum.di.fake.FakeAppContainer
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.playback.PlaybackState
import com.dewijones92.totum.playback.fake.FakePlaybackController
import com.dewijones92.totum.theme.TotumTheme
import com.dewijones92.totum.ui.ask.ASK_SCREEN_TAG
import com.dewijones92.totum.ui.ask.AskRequests
import com.dewijones92.totum.ui.player.FULL_PLAYER_TAG
import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Rule
import org.junit.Test

/** ADR 88: Back closes what is in front, also when the shell was drawn anew with a page open under the player. */
class BackClosesWhatIsInFrontTest {

    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val channels = object : ChannelRepository {
        override suspend fun fetchChannelVideos(channelUrl: HttpUrl) =
            ChannelVideosResult.Success("UCaaaaaaaaaaaaaaaaaaaaaa", CHANNEL, emptyList())
    }
    private val container = FakeAppContainer(channelRepository = channels)
    private val player = container.playbackController as FakePlaybackController
    private val openPlayer = mutableIntStateOf(0)
    private val restoring = StateRestorationTester(compose)

    private fun text(id: Int): String = compose.activity.getString(id)

    @After
    fun forgetWhatWasAskedFor() = AskRequests.consumed()

    private fun show() {
        restoring.setContent {
            TotumTheme { AppShell(container, askForNotifications = {}, openPlayerRequest = openPlayer.intValue) }
        }
        compose.waitForIdle()
    }

    private fun openAsk() {
        compose.runOnUiThread { AskRequests.handle(Intent(AskRequests.ACTION_ASK), via = "test") }
        compose.waitForIdle()
        compose.onNodeWithTag(ASK_SCREEN_TAG).assertIsDisplayed()
    }

    private fun openThePlayer() {
        compose.runOnIdle { player.emitState(PLAYING) }
        compose.runOnIdle { openPlayer.intValue++ }
        compose.waitForIdle()
        compose.onNodeWithTag(FULL_PLAYER_TAG).assertIsDisplayed()
    }

    private fun throughTheFloatingWindow() {
        val activity = compose.activity
        listOf(true, false).forEach { floating ->
            compose.runOnUiThread {
                activity.onPictureInPictureModeChanged(floating, activity.resources.configuration)
            }
            compose.waitForIdle()
        }
    }

    private fun back() {
        compose.runOnUiThread { compose.activity.onBackPressedDispatcher.onBackPressed() }
        compose.waitForIdle()
        assertFalse("back left the app", compose.activity.isFinishing)
    }

    private fun backClosesOnlyThePlayer() {
        compose.onNodeWithTag(FULL_PLAYER_TAG).assertIsDisplayed()
        back()
        compose.onNodeWithTag(FULL_PLAYER_TAG).assertDoesNotExist()
    }

    @Test
    fun askUnderThePlayerStaysOpenAfterTheFloatingWindow() {
        show()
        openAsk()
        openThePlayer()

        throughTheFloatingWindow()

        backClosesOnlyThePlayer()
        compose.onNodeWithTag(ASK_SCREEN_TAG).assertIsDisplayed()
        back()
        compose.onNodeWithTag(ASK_SCREEN_TAG).assertDoesNotExist()
    }

    @Test
    fun aPageOfATabUnderThePlayerStaysOpenAfterAndroidRestoredTheApp() {
        show()
        compose.onNodeWithText(text(R.string.destination_library)).performClick()
        compose.openDownloadsInLibrary()
        openThePlayer()

        restoring.emulateSavedInstanceStateRestore()
        compose.waitForIdle()

        backClosesOnlyThePlayer()
        compose.onNodeWithText(text(R.string.library_empty_headline)).assertExists()
        back()
        compose.onNodeWithText(text(R.string.library_empty_headline)).assertDoesNotExist()
    }

    @Test
    fun aChannelOverAskClosesFirstAfterTheFloatingWindow() {
        show()
        openAsk()
        compose.runOnUiThread {
            container.sharedPages.open(
                SharedLink.Channel(HttpUrl.of("https://www.youtube.com/@walking"), id = null, name = "@walking"),
                unnamed = "YouTube channel",
            )
        }
        compose.waitUntil(WAIT_MS) { channelIsOpen() }

        throughTheFloatingWindow()
        compose.waitUntil(WAIT_MS) { channelIsOpen() }
        back()

        assertFalse("the channel's page is still open", channelIsOpen())
        compose.onNodeWithTag(ASK_SCREEN_TAG).assertIsDisplayed()
    }

    @Test
    fun aPageIsInFrontAgainWhenThePlayerHasNothingToShow() {
        show()
        openAsk()
        openThePlayer()
        compose.runOnIdle { player.emitState(null) }
        compose.waitForIdle()
        compose.onNodeWithTag(FULL_PLAYER_TAG).assertDoesNotExist()

        back()

        compose.onNodeWithTag(ASK_SCREEN_TAG).assertDoesNotExist()
    }

    private fun channelIsOpen() = compose.onAllNodesWithText(CHANNEL).fetchSemanticsNodes().isNotEmpty()

    private companion object {
        const val WAIT_MS = 10_000L
        const val CHANNEL = "The Walking Channel"
        val PLAYING = PlaybackState(
            itemId = MediaItemId("now"),
            title = "Item now",
            artist = "A made-up maker",
            artworkUrl = null,
            isPlaying = true,
            positionMs = 1_000,
            durationMs = 600_000,
            speed = 1f,
        )
    }
}
