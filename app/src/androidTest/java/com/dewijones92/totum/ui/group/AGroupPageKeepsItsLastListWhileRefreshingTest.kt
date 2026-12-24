package com.dewijones92.totum.ui.group

import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.test.platform.app.InstrumentationRegistry
import com.dewijones92.totum.R
import com.dewijones92.totum.common.HttpUrl
import com.dewijones92.totum.data.group.FakeSourceGroupStore
import com.dewijones92.totum.data.group.GroupFeed
import com.dewijones92.totum.di.fake.FakeAppContainer
import com.dewijones92.totum.domain.MediaItem
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.MediaSource
import com.dewijones92.totum.domain.SourceGroup
import com.dewijones92.totum.domain.SourceGroupId
import com.dewijones92.totum.domain.SourceId
import com.dewijones92.totum.theme.TotumTheme
import com.dewijones92.totum.ui.common.ProvidePlayStates
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.runBlocking
import org.junit.Rule
import org.junit.Test

/** Report 20261103T193146: a group page was blank for about 13 seconds while it asked every channel again. */
class AGroupPageKeepsItsLastListWhileRefreshingTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val channel = MediaSource.VideoChannel(
        id = SourceId("https://www.youtube.com/channel/UC1"),
        title = "A channel",
        channelUrl = HttpUrl.of("https://www.youtube.com/channel/UC1"),
        artworkUrl = null,
    )
    private val group = SourceGroup(SourceGroupId("g"), "Football", listOf(channel))

    private fun video(title: String) = MediaItem(
        id = MediaItemId(title),
        sourceId = channel.id,
        title = title,
        publishedAt = null,
        duration = null,
        mediaUrl = HttpUrl.of("https://x.test/video.mp4"),
    )

    @Test
    fun theLastListStaysUnderTheRefreshingLineUntilTheNewOneArrives() {
        var asked = 0
        val mayAnswer = CompletableDeferred<Unit>()
        val feed = GroupFeed {
            if (asked++ == 0) {
                listOf(video(OLD))
            } else {
                mayAnswer.await()
                listOf(video(NEW), video(OLD))
            }
        }
        runBlocking { feed.itemsFor(group) }
        val container = FakeAppContainer(sourceGroupStore = FakeSourceGroupStore(listOf(group)), groupFeed = feed)
        composeTestRule.setContent {
            TotumTheme { ProvidePlayStates(container, onOpenSource = {}) { GroupScreen(container, "g", onBack = {}) } }
        }

        composeTestRule.waitUntil(TIMEOUT_MS) {
            composeTestRule.onAllNodesWithTag(REFRESHING).fetchSemanticsNodes().isNotEmpty()
        }
        composeTestRule.onNodeWithText(context.getString(R.string.group_refreshing)).assertExists()
        composeTestRule.onNodeWithText(OLD).assertExists()

        mayAnswer.complete(Unit)
        composeTestRule.waitUntil(TIMEOUT_MS) {
            composeTestRule.onAllNodesWithText(NEW).fetchSemanticsNodes().isNotEmpty() &&
                composeTestRule.onAllNodesWithTag(REFRESHING).fetchSemanticsNodes().isEmpty()
        }
        composeTestRule.onNodeWithText(OLD).assertExists()
    }

    private companion object {
        const val REFRESHING = "group-refreshing-divider"
        const val OLD = "The last list"
        const val NEW = "A newer video"
        const val TIMEOUT_MS = 10_000L
    }
}
