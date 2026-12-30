package com.dewijones92.totum.playback

import com.dewijones92.totum.common.HttpUrl
import com.dewijones92.totum.data.history.fake.InMemoryPlayHistoryStore
import com.dewijones92.totum.data.queue.QueueGroup
import com.dewijones92.totum.data.sponsorblock.SkipSegmentSource
import com.dewijones92.totum.domain.MediaItem
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.PlayHandle
import com.dewijones92.totum.domain.PlayableItem
import com.dewijones92.totum.domain.SourceId
import com.dewijones92.totum.innertube.history.fake.FakeYouTubeWatchHistory
import com.dewijones92.totum.playback.fake.FakePlaybackController
import com.dewijones92.totum.queue.PlaybackQueue
import com.dewijones92.totum.queue.QueueNotice
import com.dewijones92.totum.video.VideoPlaybackLauncher
import com.dewijones92.totum.video.VideoResolver
import com.dewijones92.totum.ytdlp.fake.FakeYtDlpEngine
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class TvRefusalsTest {

    private val dispatcher = UnconfinedTestDispatcher()
    private val controller = FakePlaybackController()
    private val told = mutableListOf<QueueNotice>()
    private val queue = PlaybackQueue(
        controller,
        VideoPlaybackLauncher(
            VideoResolver(FakeYtDlpEngine(), SkipSegmentSource { emptyList() }),
            controller,
            FakeYouTubeWatchHistory(),
            InMemoryPlayHistoryStore(),
        ),
        CoroutineScope(dispatcher),
    )

    private fun episode(id: String) = PlayableItem(
        item = MediaItem(
            id = MediaItemId(id),
            sourceId = SourceId("feed"),
            title = id,
            publishedAt = null,
            duration = null,
            mediaUrl = HttpUrl.of("https://feed.test/$id.mp3"),
        ),
        handle = PlayHandle.Podcast(audioUrl = HttpUrl.of("https://feed.test/$id.mp3")),
    )

    private fun TestScope.playing(
        items: List<String> = listOf("one", "two", "three"),
        autoPlay: Boolean = true,
        sleepsAfter: String? = null,
    ) {
        TvRefusals(
            events = controller.events,
            queue = queue,
            isEnabled = { autoPlay },
            sleepsAfter = { it.value == sleepsAfter },
            scope = backgroundScope,
        ).start()
        backgroundScope.launch(dispatcher) { queue.notices.collect { told += it } }
        queue.playAll(items.map(::episode), QueueGroup("group", "A group"))
        runCurrent()
        assertEquals("one", current())
    }

    private fun TestScope.refused(mayMoveOn: Boolean) {
        controller.refuseThere("Living room", "cannot play this", mayMoveOn)
        runCurrent()
    }

    private fun current() = controller.state.value!!.itemId.value

    @Test
    fun `the queue goes on past an item the TV would not play and says so once`() = runTest(dispatcher) {
        playing()

        refused(mayMoveOn = true)

        assertEquals("two", current())
        assertEquals(
            listOf(Triple("one", "Living room", "cannot play this")),
            told.filterIsInstance<QueueNotice.WouldNotPlayThere>()
                .map { Triple(it.item.item.id.value, it.device, it.reason) },
        )
    }

    @Test
    fun `a file that is gone is passed over with words that do not blame the TV`() = runTest(dispatcher) {
        playing()

        controller.refuseThere("Living room", "the file is no longer there", mayMoveOn = true, fileIsGone = true)
        runCurrent()

        assertEquals("two", current())
        assertEquals(listOf("one"), told.filterIsInstance<QueueNotice.FileIsGone>().map { it.item.item.id.value })
        assertEquals(emptyList<QueueNotice>(), told.filterIsInstance<QueueNotice.WouldNotPlayThere>())
    }

    @Test
    fun `an item whose address ran out goes on from its place with a new one, and nobody is told`() =
        runTest(dispatcher) {
            playing()
            controller.emitState(controller.state.value!!.copy(positionMs = 90_000))
            controller.played.clear()

            controller.refuseThere("Living room", "it ran out", mayMoveOn = false, wantsANewAddress = true)
            runCurrent()

            assertEquals("it was asked for again", 1, controller.played.size)
            assertEquals("one", current())
            assertEquals(90_000L, controller.lastStartPositionMs)
            assertEquals("and it plays", true, controller.state.value?.wantsToPlay)
            assertEquals(emptyList<QueueNotice>(), told)
        }

    @Test
    fun `paused while its source was looked at, it gets its new address and stays paused`() = runTest(dispatcher) {
        playing()
        controller.played.clear()

        controller.refuseThere("Living room", "it ran out", mayMoveOn = false, wantsANewAddress = true, isPaused = true)
        runCurrent()

        assertEquals("it was asked for again", 1, controller.played.size)
        assertEquals(false, controller.state.value?.wantsToPlay)
    }

    @Test
    fun `it waits when it is the TV and not the item`() = runTest(dispatcher) {
        playing()

        refused(mayMoveOn = false)

        staysOnTheFirst()
    }

    @Test
    fun `it waits when nothing is to follow by itself`() = runTest(dispatcher) {
        playing(autoPlay = false)

        refused(mayMoveOn = true)

        staysOnTheFirst()
    }

    @Test
    fun `it waits when the sleep timer stops after this item`() = runTest(dispatcher) {
        playing(sleepsAfter = "one")

        refused(mayMoveOn = true)

        staysOnTheFirst()
    }

    @Test
    fun `it waits when there is nothing after it`() = runTest(dispatcher) {
        playing(items = listOf("one"))

        refused(mayMoveOn = true)

        staysOnTheFirst()
    }

    private fun staysOnTheFirst() {
        assertEquals("one", current())
        assertEquals(emptyList<QueueNotice>(), told.filterIsInstance<QueueNotice.WouldNotPlayThere>())
    }
}
