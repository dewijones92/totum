package com.dewijones92.totum.ui.queue

import androidx.compose.foundation.layout.heightIn
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.dewijones92.totum.common.HttpUrl
import com.dewijones92.totum.data.queue.QueueGroup
import com.dewijones92.totum.di.fake.FakeAppContainer
import com.dewijones92.totum.domain.MediaItem
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.PlayHandle
import com.dewijones92.totum.domain.PlayableItem
import com.dewijones92.totum.domain.SourceId
import com.dewijones92.totum.playback.PlaybackState
import com.dewijones92.totum.playback.fake.FakePlaybackController
import com.dewijones92.totum.queue.PlaybackQueue
import com.dewijones92.totum.theme.TotumTheme
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Rule
import org.junit.Test

class JumpToPlayingLandsOnItTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private var height by mutableStateOf(Dp.Infinity)

    private fun playable(id: String) = PlayableItem(
        item = MediaItem(
            id = MediaItemId(id),
            sourceId = SourceId("s"),
            title = id,
            publishedAt = null,
            duration = null,
            mediaUrl = HttpUrl.of("https://x.test/$id.mp3"),
        ),
        handle = PlayHandle.Podcast(),
    )

    @Test
    fun theJumpButtonShowsThePlayingItemBelowManyAddedByYouRuns() {
        val container = FakeAppContainer()
        val queue = container.playbackQueue
        repeat(RUNS) { run ->
            queue.enqueue(playable("mine-$run"))
            queue.enqueueAll(
                listOf(playable("show-$run-a"), playable("show-$run-b")),
                QueueGroup("show-$run", "Show $run")
            )
        }
        queue.enqueueAll((1..TAIL).map { playable("tail-$it") })
        queue.jumpTo(queue.state.value.entries.indexOfFirst { it.item.item.id.value == PLAYING })
        composeTestRule.setContent { TotumTheme { QueueScreen(container) } }
        composeTestRule.waitForIdle()
        composeTestRule.onAllNodes(hasScrollToNodeAction()).onFirst().performScrollToIndex(0)

        composeTestRule.onNodeWithTag(JUMP_TO_PLAYING_TAG).performClick()
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithText(PLAYING).assertIsDisplayed()
    }

    /** The queue page open on the first of many items, and what starts one far below it. */
    private fun openOnTheFirst(): (startsAt: Int) -> Unit {
        val queue = FakeAppContainer().also { container ->
            container.playbackQueue.playAll((1..MANY).map { playable("item-$it") })
            container.playbackQueue.awaitCurrent("item-1")
            composeTestRule.setContent { TotumTheme { QueueScreen(container, Modifier.heightIn(max = height)) } }
            composeTestRule.waitForIdle()
            composeTestRule.onNodeWithText("item-1").assertIsDisplayed()
        }.playbackQueue
        return { number ->
            queue.jumpTo(number - 1)
            queue.awaitCurrent("item-$number")
            composeTestRule.waitForIdle()
        }
    }

    private fun PlaybackQueue.awaitCurrent(id: String) = runBlocking {
        withTimeout(WAIT_MS) { state.first { it.current?.item?.item?.id?.value == id } }
    }

    @Test
    fun anItemThatStartsJustAfterTheQueueOpenedIsShownToo() {
        val startAnother = openOnTheFirst()

        startAnother(FAR)

        composeTestRule.onNodeWithText("item-$FAR").assertIsDisplayed()
    }

    /** The row may be the one that was just tapped, and a second tap would else meet another one. */
    @Test
    fun aRowThatIsCutOffAtTheEdgeIsNotMovedWhenItStarts() {
        val startAnother = openOnTheFirst()
        height = composeTestRule.onNodeWithText("item-$CUT_OFF").getUnclippedBoundsInRoot().top + A_BIT_OF_IT
        composeTestRule.waitForIdle()

        startAnother(CUT_OFF)

        composeTestRule.onNodeWithText("item-1").assertIsDisplayed()
    }

    @Test
    fun aListThatWasMovedStaysWhereItIsWhenAnotherItemStarts() {
        val startAnother = openOnTheFirst()
        composeTestRule.onAllNodes(hasScrollToNodeAction()).onFirst().performScrollToIndex(READING_AT)

        startAnother(FAR)

        composeTestRule.onNodeWithText("item-$READING_AT").assertIsDisplayed()
        composeTestRule.onNodeWithText("item-$FAR").assertDoesNotExist()
    }

    @Test
    fun aPageThatHasBeenOpenForAWhileDoesNotFollowByItself() {
        val startAnother = openOnTheFirst()
        composeTestRule.mainClock.advanceTimeBy(JUST_OPENED_MS + 1)

        startAnother(FAR)

        composeTestRule.onNodeWithText("item-1").assertIsDisplayed()
        composeTestRule.onNodeWithText("item-$FAR").assertDoesNotExist()
    }

    @Test
    fun theJumpButtonStaysVisibleAndWorksWhileCastingThisPhonesQueue() {
        val controller = FakePlaybackController()
        val container = FakeAppContainer(playbackController = controller)
        val queue = container.playbackQueue
        queue.enqueueAll((1..MANY).map { playable("item-$it") })
        controller.nearbyDeviceFlow.value = "Living Room TV"
        controller.emitState(
            PlaybackState(
                itemId = MediaItemId("item-$FAR"),
                title = "item-$FAR",
                artist = null,
                artworkUrl = null,
                isPlaying = true,
                wantsToPlay = true,
                positionMs = 1_000L,
                durationMs = 60_000L,
                speed = 1f,
                onCastDevice = true,
                castDeviceName = "Living Room TV",
            ),
        )
        composeTestRule.setContent { TotumTheme { QueueScreen(container) } }
        composeTestRule.waitForIdle()
        composeTestRule.onAllNodes(hasScrollToNodeAction()).onFirst().performScrollToIndex(0)

        composeTestRule.onNodeWithTag(JUMP_TO_PLAYING_TAG).performClick()
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithText("item-$FAR").assertIsDisplayed()
    }

    private companion object {
        const val RUNS = 20
        const val TAIL = 30
        const val PLAYING = "tail-20"
        const val MANY = 80
        const val FAR = 60
        const val READING_AT = 20
        const val CUT_OFF = 3
        val A_BIT_OF_IT = 4.dp
        const val WAIT_MS = 10_000L
    }
}
