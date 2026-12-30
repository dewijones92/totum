package com.dewijones92.totum.ui.queue

import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTouchInput
import androidx.test.platform.app.InstrumentationRegistry
import com.dewijones92.totum.R
import com.dewijones92.totum.common.HttpUrl
import com.dewijones92.totum.data.queue.QueueGroup
import com.dewijones92.totum.di.fake.FakeAppContainer
import com.dewijones92.totum.domain.MediaItem
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.PlayHandle
import com.dewijones92.totum.domain.PlayableItem
import com.dewijones92.totum.domain.SourceId
import com.dewijones92.totum.theme.TotumTheme
import com.dewijones92.totum.ui.TestShots
import com.dewijones92.totum.ui.common.ProvidePlayStates
import com.dewijones92.totum.ui.common.SHEET_GROUP_TAG
import com.dewijones92.totum.ui.player.UpNextSection
import com.dewijones92.totum.ui.upNextControls
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

/** ADR 326: Up next in the full player offers the menu of a row's group, as the queue page does. */
class GroupMenuInUpNextTest {

    @get:Rule
    val compose = createComposeRule()

    private val container = FakeAppContainer()

    private fun playable(id: String) = PlayableItem(
        MediaItem(
            id = MediaItemId(id),
            sourceId = SourceId("s"),
            title = "Item $id",
            publishedAt = null,
            duration = null,
            mediaUrl = HttpUrl.of("https://x.test/$id.mp3"),
        ),
        PlayHandle.Podcast(),
    )

    private fun text(res: Int) = InstrumentationRegistry.getInstrumentation().targetContext.getString(res)

    private fun ids() = container.playbackQueue.state.value.entries.map { it.item.item.id.value }

    private fun show() {
        container.playbackQueue.playAll(listOf(playable("now"), playable("mine")))
        container.playbackQueue.enqueueAll(listOf(playable("a1"), playable("a2")), QueueGroup("album:a", "Group a"))
        container.playbackQueue.enqueueAll(listOf(playable("b1"), playable("b2")), QueueGroup("album:b", "Group b"))
        compose.setContent {
            TotumTheme {
                ProvidePlayStates(container, onOpenSource = {}) {
                    val queue by container.playbackQueue.state.collectAsState()
                    val controls = upNextControls(container.playbackQueue, queue.upNext).copy(
                        groupMenu = { group, open, onClose ->
                            GroupMenuInThePlayer(container, rememberPhoneSurface(container), group, open, onClose)
                        },
                    )
                    UpNextSection(controls)
                }
            }
        }
        compose.waitForIdle()
    }

    private fun openTheMenuOf(id: String) {
        compose.onNodeWithText("Item $id").performTouchInput { longClick() }
        compose.waitForIdle()
    }

    @Test
    fun theMenuOfARowOpensTheMenuOfItsGroupAndWhatItOffersIsDone() {
        show()
        openTheMenuOf("a2")

        compose.onNodeWithTag(SHEET_GROUP_TAG).performScrollTo().performClick()
        compose.waitForIdle()
        TestShots.take("up-next-group-menu")
        compose.onAllNodesWithText(text(R.string.queue_group_select)).assertCountEquals(0)
        compose.onNodeWithText(text(R.string.queue_move_to_bottom)).performScrollTo().performClick()

        val after = listOf("now", "mine", "b1", "b2", "a1", "a2")
        runCatching { compose.waitUntil(WAIT_MS) { ids() == after } }
        assertEquals(after, ids())
    }

    @Test
    fun aRowInNoGroupOffersNone() {
        show()
        openTheMenuOf("mine")

        compose.onNodeWithText(text(R.string.queue_play_instead)).assertExists()
        compose.onAllNodesWithTag(SHEET_GROUP_TAG).assertCountEquals(0)
    }

    private companion object {
        const val WAIT_MS = 10_000L
    }
}
