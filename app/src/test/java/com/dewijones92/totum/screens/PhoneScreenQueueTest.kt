package com.dewijones92.totum.screens

import com.dewijones92.totum.common.HttpUrl
import com.dewijones92.totum.data.history.fake.InMemoryPlayHistoryStore
import com.dewijones92.totum.data.sponsorblock.SkipSegmentSource
import com.dewijones92.totum.domain.ItemFace
import com.dewijones92.totum.domain.ItemShield
import com.dewijones92.totum.domain.MediaItem
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.PlayHandle
import com.dewijones92.totum.domain.PlayState
import com.dewijones92.totum.domain.PlayableItem
import com.dewijones92.totum.domain.SourceId
import com.dewijones92.totum.innertube.history.fake.FakeYouTubeWatchHistory
import com.dewijones92.totum.playback.cast.ScreenRowPlayed
import com.dewijones92.totum.playback.fake.FakePlaybackController
import com.dewijones92.totum.queue.PlaybackQueue
import com.dewijones92.totum.ui.common.mediaItemFacts
import com.dewijones92.totum.video.VideoPlaybackLauncher
import com.dewijones92.totum.video.VideoResolver
import com.dewijones92.totum.ytdlp.fake.FakeYtDlpEngine
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import kotlin.time.Duration.Companion.minutes

@OptIn(ExperimentalCoroutinesApi::class)
class PhoneScreenQueueTest {

    private val dispatcher = StandardTestDispatcher()
    private val controller = FakePlaybackController()
    private val at = Instant.parse("2026-12-22T12:00:00Z")
    private val states = mutableMapOf<MediaItemId, PlayState>()

    private fun queue() = PlaybackQueue(
        controller = controller,
        launcher = VideoPlaybackLauncher(
            VideoResolver(FakeYtDlpEngine(), SkipSegmentSource { emptyList() }),
            controller,
            FakeYouTubeWatchHistory(),
            InMemoryPlayHistoryStore(),
        ),
        scope = CoroutineScope(dispatcher),
    )

    private fun episode(n: Int) = PlayableItem(
        item = MediaItem(
            id = MediaItemId("ep:$n"),
            sourceId = SourceId("feed"),
            title = "Episode $n",
            publishedAt = at.minusSeconds(86_400L * n),
            duration = 42.minutes,
            mediaUrl = HttpUrl.of("https://feed.test/ep$n.mp3"),
            thumbnailUrl = HttpUrl.of("https://feed.test/ep$n.jpg"),
            author = "The Show",
        ),
        handle = PlayHandle.Podcast(audioUrl = HttpUrl.of("https://feed.test/ep$n.mp3")),
    )

    private fun TestScope.loaded(count: Int, shield: ItemShield? = null): Pair<PlaybackQueue, PhoneScreenQueue> {
        val queue = queue()
        val screens = if (shield == null) {
            PhoneScreenQueue(queue, { states }, CoroutineScope(dispatcher), now = { at })
        } else {
            PhoneScreenQueue(queue, { states }, CoroutineScope(dispatcher), shield, now = { at })
        }
        queue.playAll((0 until count).map(::episode))
        advanceUntilIdle()
        return queue to screens
    }

    @Test
    fun `the page around what plays starts a few rows before it, marks it, and never sends the whole queue`() =
        runTest(dispatcher) {
            val (queue, screens) = loaded(DEWIS_QUEUE)
            queue.jumpTo(4_000)
            advanceUntilIdle()

            val page = screens.page(from = null, count = 40)

            assertEquals(DEWIS_QUEUE, page.total)
            assertEquals(4_000, page.current)
            assertEquals(3_995, page.from)
            assertEquals(40, page.rows.size)
            assertEquals(listOf(4_000), page.rows.filter { it.current }.map { it.position })
            assertEquals("ep:4000", page.rows.single { it.current }.key)
        }

    @Test
    fun `a page asked for from a row runs to the end of the queue and no further`() = runTest(dispatcher) {
        val (_, screens) = loaded(DEWIS_QUEUE)

        val tail = screens.page(from = DEWIS_QUEUE - 9, count = 40)
        val past = screens.page(from = DEWIS_QUEUE + 5, count = 40)

        assertEquals((DEWIS_QUEUE - 9 until DEWIS_QUEUE).toList(), tail.rows.map { it.position })
        assertTrue(past.rows.isEmpty())
        assertEquals(DEWIS_QUEUE, past.from)
    }

    @Test
    fun `a row's title and picture come through the spoiler shield, and its facts are the app's row facts`() =
        runTest(dispatcher) {
            val shield = object : ItemShield {
                override fun face(item: MediaItem): ItemFace =
                    if (item.id.value == "ep:1") {
                        ItemFace("🛡️ Result hidden", item.thumbnailUrl, item.duration, shielded = true)
                    } else {
                        ItemFace(item.title, item.thumbnailUrl, item.duration)
                    }
            }
            val (queue, screens) = loaded(3, shield)

            val rows = screens.page(from = 0, count = 3).rows

            assertEquals(listOf("Episode 0", "🛡️ Result hidden", "Episode 2"), rows.map { it.title })
            assertNull("a shielded row's picture could give the result away", rows[1].thumbnail)
            assertEquals("https://feed.test/ep0.jpg", rows[0].thumbnail)
            assertEquals("42:00", rows[0].length)
            val first = queue.state.value.entries[0].item
            assertEquals(mediaItemFacts(first.item, first.pillar, at), rows[0].facts)
            assertTrue(rows[0].facts.toString(), rows[0].facts.any { "The Show" in it })
        }

    @Test
    fun `each row says whether it was played, part played or not yet`() = runTest(dispatcher) {
        val (_, screens) = loaded(3)
        states[MediaItemId("ep:0")] = PlayState.Played
        states[MediaItemId("ep:1")] = PlayState.InProgress(60_000, 2_520_000)

        val rows = screens.page(from = 0, count = 3).rows

        assertEquals(
            listOf(ScreenRowPlayed.PLAYED, ScreenRowPlayed.PART, ScreenRowPlayed.UNPLAYED),
            rows.map { it.played },
        )
    }

    @Test
    fun `a tapped row plays as a tap on that row in the Queue tab does`() = runTest(dispatcher) {
        val (queue, screens) = loaded(300)
        val (tabQueue, _) = loaded(300)
        tabQueue.jumpTo(217)
        advanceUntilIdle()

        assertNull(screens.play(217, "ep:217"))
        advanceUntilIdle()

        assertEquals(217, queue.state.value.currentIndex)
        assertEquals(tabQueue.state.value.currentIndex, queue.state.value.currentIndex)
        assertEquals("ep:217", controller.played.last())
    }

    @Test
    fun `a row that moved since the page read it still plays the item the page showed`() = runTest(dispatcher) {
        val (queue, screens) = loaded(30)
        queue.removeAt(29)
        queue.move(20, 0)
        advanceUntilIdle()

        assertNull(screens.play(20, "ep:20"))
        advanceUntilIdle()

        assertEquals("ep:20", controller.played.last())
        assertEquals(0, queue.state.value.currentIndex)
    }

    @Test
    fun `a row that left the queue is refused in words and nothing plays`() = runTest(dispatcher) {
        val (_, screens) = loaded(5)
        val before = controller.played.toList()

        val refusal = screens.play(3, "ep:999")
        advanceUntilIdle()

        assertEquals("that item is no longer in the queue", refusal)
        assertEquals(before, controller.played.toList())
    }

    @Test
    fun `the version moves when the queue changes, so a page knows to read it again`() = runTest(dispatcher) {
        val (queue, screens) = loaded(5)
        val before = screens.version()

        queue.jumpTo(3)
        advanceUntilIdle()

        assertTrue("version ${screens.version()} did not move from $before", screens.version() > before)
        assertEquals(screens.version(), screens.page(null, 1).version)
    }

    private companion object {
        const val DEWIS_QUEUE = 6_869
    }
}
