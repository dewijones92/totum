package com.dewijones92.totum.ui

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.dewijones92.totum.SharedLink
import com.dewijones92.totum.common.HttpUrl
import com.dewijones92.totum.common.Page
import com.dewijones92.totum.data.channel.ChannelRepository
import com.dewijones92.totum.data.channel.ChannelVideosResult
import com.dewijones92.totum.di.fake.FakeAppContainer
import com.dewijones92.totum.innertube.feeds.FeedVideo
import com.dewijones92.totum.innertube.playlists.PlaylistVideosResult
import com.dewijones92.totum.innertube.playlists.fake.FakeYouTubePlaylists
import com.dewijones92.totum.theme.TotumTheme
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ASharedLinkOpensItsPageTest {

    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    private val channels = object : ChannelRepository {
        override suspend fun fetchChannelVideos(channelUrl: HttpUrl) =
            ChannelVideosResult.Success("UCaaaaaaaaaaaaaaaaaaaaaa", "The Walking Channel", emptyList())
    }

    private val container = FakeAppContainer(
        channelRepository = channels,
        youTubePlaylists = FakeYouTubePlaylists(
            videos = PlaylistVideosResult.Success(
                Page.last(listOf(video("aaaaaaaaaaa", "Over the hill"), video("bbbbbbbbbbb", "Along the river"))),
                title = "Long walks",
            ),
        ),
    )

    @Test
    fun `a shared playlist opens its page under its own name and back closes it`() {
        show()

        rule.runOnUiThread { container.sharedPages.open(SharedLink.Playlist("PLlongwalks01", music = false)) }

        waitForText("Long walks")
        waitForText("Along the river")
        assertNull("the request was left waiting, so it would open again", container.sharedPages.requested.value)
        TestShots.take("shared-playlist-page")
        back()
        rule.waitUntil(TIMEOUT_MS) { rule.onAllNodesWithText("Long walks").fetchSemanticsNodes().isEmpty() }
    }

    @Test
    fun `a shared channel opens its page and back returns to the app`() {
        show()

        rule.runOnUiThread {
            container.sharedPages.open(
                SharedLink.Channel(HttpUrl.of("https://www.youtube.com/@walking"), id = null, name = "@walking"),
                unnamed = "YouTube channel",
            )
        }

        waitForText("The Walking Channel")
        TestShots.take("shared-channel-page")
        back()
        rule.waitUntil(TIMEOUT_MS) { rule.onAllNodesWithText("The Walking Channel").fetchSemanticsNodes().isEmpty() }
        assertTrue("back left the app", !rule.activity.isFinishing)
    }

    private fun show() {
        rule.setContent { TotumTheme { AppShell(container, askForNotifications = {}) } }
        rule.waitForIdle()
    }

    private fun back() = rule.runOnUiThread { rule.activity.onBackPressedDispatcher.onBackPressed() }

    private fun waitForText(text: String) {
        rule.waitUntil(TIMEOUT_MS) { rule.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty() }
        rule.onAllNodesWithText(text).onFirst().assertIsDisplayed()
    }

    private fun video(id: String, title: String) = FeedVideo(
        videoId = id,
        title = title,
        author = "Somebody",
        durationSeconds = 600,
        thumbnailUrl = null,
        watchUrl = HttpUrl.of("https://www.youtube.com/watch?v=$id"),
    )

    private companion object {
        const val TIMEOUT_MS = 10_000L
    }
}
