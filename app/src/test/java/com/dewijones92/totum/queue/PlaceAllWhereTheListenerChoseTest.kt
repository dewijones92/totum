package com.dewijones92.totum.queue

import com.dewijones92.totum.common.HttpUrl
import com.dewijones92.totum.data.history.fake.InMemoryPlayHistoryStore
import com.dewijones92.totum.data.queue.PlayPlacement
import com.dewijones92.totum.data.queue.QueueGroup
import com.dewijones92.totum.data.sponsorblock.SkipSegmentSource
import com.dewijones92.totum.data.targets.QueueMode
import com.dewijones92.totum.domain.MediaItem
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.PlayHandle
import com.dewijones92.totum.domain.PlayableItem
import com.dewijones92.totum.domain.SourceId
import com.dewijones92.totum.innertube.history.fake.FakeYouTubeWatchHistory
import com.dewijones92.totum.playback.fake.FakePlaybackController
import com.dewijones92.totum.video.VideoPlaybackLauncher
import com.dewijones92.totum.video.VideoResolver
import com.dewijones92.totum.ytdlp.fake.FakeYtDlpEngine
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PlaceAllWhereTheListenerChoseTest {

    private class Sent(val mode: QueueMode, val ids: List<String>, val group: String?, val startAt: String?) {
        override fun toString() = "$mode:${ids.joinToString("+")}${group?.let { " in $it" } ?: ""}"
    }

    private val dispatcher = StandardTestDispatcher()
    private val controller = FakePlaybackController()
    private val sent = mutableListOf<Sent>()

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

    private fun PlaybackQueue.sendingToATarget() = also { queue ->
        queue.destination = QueueDestination { items, mode, group, startAt ->
            sent += Sent(mode, items.map { it.item.id.value }, group?.title, startAt?.value)
            true
        }
    }

    private fun podcast(id: String) = PlayableItem(
        MediaItem(
            id = MediaItemId(id),
            sourceId = SourceId("feed"),
            title = id,
            publishedAt = null,
            duration = null,
            mediaUrl = HttpUrl.of("https://feeds.example.com/$id.mp3"),
        ),
        PlayHandle.Podcast(),
    )

    private fun PlaybackQueue.ids() = state.value.entries.map { it.item.item.id.value }

    private fun PlaybackQueue.playing() = state.value.current?.item?.item?.id?.value

    private suspend fun PlaybackQueue.startedWith(playing: String, vararg rest: String): PlaybackQueue {
        playNow(podcast(playing))
        rest.forEach { enqueue(podcast(it)) }
        return this
    }

    private val run = listOf("r1", "r2", "r3").map(::podcast)

    @Test
    fun `now plays the run at once, in the queue at the playing place as playAll always did`() =
        runTest(dispatcher) {
            val q = queue().startedWith("old", "x")
            advanceUntilIdle()

            q.placeAll(PlayPlacement.NOW, run)
            advanceUntilIdle()

            assertEquals("r1", q.playing())
            assertEquals(listOf("old", "r1", "r2", "r3", "x"), q.ids())
        }

    @Test
    fun `after this one leaves the playing item playing and puts the run straight behind it`() = runTest(dispatcher) {
        val q = queue().startedWith("now", "x", "y")
        advanceUntilIdle()

        q.placeAll(PlayPlacement.AFTER_CURRENT, run)
        advanceUntilIdle()

        assertEquals("now", q.playing())
        assertEquals(listOf("now", "r1", "r2", "r3", "x", "y"), q.ids())
    }

    @Test
    fun `end of queue leaves the playing item playing and puts the run behind everything`() = runTest(dispatcher) {
        val q = queue().startedWith("now", "x", "y")
        advanceUntilIdle()

        q.placeAll(PlayPlacement.END, run)
        advanceUntilIdle()

        assertEquals("now", q.playing())
        assertEquals(listOf("now", "x", "y", "r1", "r2", "r3"), q.ids())
    }

    @Test
    fun `after this one stacks behind a play next chain instead of jumping in front of it`() = runTest(dispatcher) {
        val q = queue().startedWith("now", "x")
        advanceUntilIdle()
        q.playNext(podcast("a"))
        q.playNext(podcast("b"))

        q.placeAll(PlayPlacement.AFTER_CURRENT, run)
        advanceUntilIdle()

        assertEquals(listOf("now", "a", "b", "r1", "r2", "r3", "x"), q.ids())
    }

    @Test
    fun `two runs placed after this one play in the order they were chosen`() = runTest(dispatcher) {
        val q = queue().startedWith("now", "x")
        advanceUntilIdle()

        q.placeAll(PlayPlacement.AFTER_CURRENT, listOf(podcast("p1"), podcast("p2")))
        q.placeAll(PlayPlacement.AFTER_CURRENT, listOf(podcast("q1")))
        advanceUntilIdle()

        assertEquals(listOf("now", "p1", "p2", "q1", "x"), q.ids())
    }

    @Test
    fun `a shuffled run keeps its shuffled order wherever it is placed`() = runTest(dispatcher) {
        val shuffled = listOf("r3", "r1", "r2").map(::podcast)
        val q = queue().startedWith("now", "x")
        advanceUntilIdle()

        q.placeAll(PlayPlacement.AFTER_CURRENT, shuffled)
        advanceUntilIdle()

        assertEquals(listOf("now", "r3", "r1", "r2", "x"), q.ids())
    }

    @Test
    fun `with nothing playing after this one and end of queue still file the run in order`() = runTest(dispatcher) {
        val after = queue()
        after.placeAll(PlayPlacement.AFTER_CURRENT, run)
        advanceUntilIdle()
        val end = queue()
        end.placeAll(PlayPlacement.END, run)
        advanceUntilIdle()

        assertEquals(listOf("r1", "r2", "r3"), after.ids())
        assertEquals(listOf("r1", "r2", "r3"), end.ids())
    }

    @Test
    fun `with nothing playing after this one and end of queue start the run as well`() = runTest(dispatcher) {
        listOf(PlayPlacement.AFTER_CURRENT, PlayPlacement.END).forEach { placement ->
            val q = queue()

            q.placeAll(placement, run)
            advanceUntilIdle()

            assertEquals("$placement starts the first item of the run", "r1", q.playing())
        }
    }

    @Test
    fun `with nothing playing after this one files the run behind the remembered place and plays its first item`() =
        runTest(dispatcher) {
            val q = queue().startedWith("old", "x")
            advanceUntilIdle()
            controller.emitState(null)

            q.placeAll(PlayPlacement.AFTER_CURRENT, run)
            advanceUntilIdle()

            assertEquals(listOf("old", "r1", "r2", "r3", "x"), q.ids())
            assertEquals("r1", q.playing())
        }

    @Test
    fun `with nothing playing end of queue files the run behind everything and plays its first item`() =
        runTest(dispatcher) {
            val q = queue().startedWith("old", "x")
            advanceUntilIdle()
            controller.emitState(null)

            q.placeAll(PlayPlacement.END, run)
            advanceUntilIdle()

            assertEquals(listOf("old", "x", "r1", "r2", "r3"), q.ids())
            assertEquals("r1", q.playing())
        }

    @Test
    fun `an item that has played to its end counts as nothing playing`() = runTest(dispatcher) {
        val q = queue().startedWith("old", "x")
        advanceUntilIdle()
        controller.endCurrent()

        q.placeAll(PlayPlacement.AFTER_CURRENT, run)
        advanceUntilIdle()

        assertEquals("r1", q.playing())
        assertEquals(listOf("old", "r1", "r2", "r3", "x"), q.ids())
    }

    @Test
    fun `a paused item is still playing, so after this one and end of queue only queue the run`() =
        runTest(dispatcher) {
            PlayPlacement.entries.filter { it != PlayPlacement.NOW }.forEach { placement ->
                val q = queue().startedWith("now", "x")
                advanceUntilIdle()
                controller.setPlaying(false)

                q.placeAll(placement, run)
                advanceUntilIdle()

                assertEquals("$placement leaves the paused item current", "now", q.playing())
                assertTrue("$placement started nothing", controller.state.value?.itemId?.value == "now")
            }
        }

    @Test
    fun `an empty queue with something peeked counts as nothing playing`() = runTest(dispatcher) {
        val q = queue()
        q.peek(podcast("peeked"))
        advanceUntilIdle()

        q.placeAll(PlayPlacement.END, run)
        advanceUntilIdle()

        assertEquals(listOf("r1", "r2", "r3"), q.ids())
        assertEquals("r1", q.playing())
    }

    @Test
    fun `with nothing playing the run starts at the item asked for, as now does`() = runTest(dispatcher) {
        val q = queue()

        q.placeAll(PlayPlacement.AFTER_CURRENT, run, startAt = MediaItemId("r2"))
        advanceUntilIdle()

        assertEquals("r2", q.playing())
    }

    @Test
    fun `with nothing playing and a target chosen the phone starts nothing and the target is sent the mode`() =
        runTest(dispatcher) {
            val q = queue().sendingToATarget()

            q.placeAll(PlayPlacement.AFTER_CURRENT, run)
            q.placeAll(PlayPlacement.END, run)
            advanceUntilIdle()

            assertEquals(listOf("NEXT:r1+r2+r3", "END:r1+r2+r3"), sent.map { it.toString() })
            assertNull(q.playing())
            assertNull(controller.state.value)
        }

    @Test
    fun `a second after this one while the first run plays only queues`() = runTest(dispatcher) {
        val q = queue()
        q.placeAll(PlayPlacement.AFTER_CURRENT, run)
        advanceUntilIdle()

        q.placeAll(PlayPlacement.AFTER_CURRENT, listOf(podcast("later")))
        advanceUntilIdle()

        assertEquals("r1", q.playing())
        assertEquals(listOf("r1", "later", "r2", "r3"), q.ids())
    }

    @Test
    fun `an empty run changes nothing for any placement`() = runTest(dispatcher) {
        val q = queue().startedWith("now", "x")
        advanceUntilIdle()

        PlayPlacement.entries.forEach { q.placeAll(it, emptyList()) }
        advanceUntilIdle()

        assertEquals(listOf("now", "x"), q.ids())
        assertEquals("now", q.playing())
    }

    @Test
    fun `an item already queued moves into the run instead of being queued twice`() = runTest(dispatcher) {
        val q = queue().startedWith("now", "r2", "x")
        advanceUntilIdle()

        q.placeAll(PlayPlacement.AFTER_CURRENT, run)
        advanceUntilIdle()

        assertEquals(listOf("now", "r1", "r2", "r3", "x"), q.ids())
    }

    @Test
    fun `the group travels with the run for every placement`() = runTest(dispatcher) {
        val album = QueueGroup("album", "Album")
        val q = queue().startedWith("now")
        advanceUntilIdle()

        q.placeAll(PlayPlacement.END, run, album)
        advanceUntilIdle()

        assertEquals(
            listOf(null, "album", "album", "album"),
            q.state.value.entries.map { it.group?.id },
        )
    }

    @Test
    fun `with a target being looked at each placement is sent as its queue mode`() = runTest(dispatcher) {
        val q = queue().sendingToATarget()

        q.placeAll(PlayPlacement.NOW, run)
        q.placeAll(PlayPlacement.AFTER_CURRENT, run)
        q.placeAll(PlayPlacement.END, run)
        advanceUntilIdle()

        assertEquals(
            listOf("PLAY:r1+r2+r3", "NEXT:r1+r2+r3", "END:r1+r2+r3"),
            sent.map { it.toString() },
        )
        assertTrue("the phone queue stays empty", q.ids().isEmpty())
    }

    @Test
    fun `a target is sent the group and the start item for now and the group for the others`() = runTest(dispatcher) {
        val album = QueueGroup("album", "Album")
        val q = queue().sendingToATarget()

        q.placeAll(PlayPlacement.NOW, run, album, startAt = MediaItemId("r2"))
        q.placeAll(PlayPlacement.AFTER_CURRENT, run, album)
        advanceUntilIdle()

        assertEquals(listOf("PLAY:r1+r2+r3 in Album", "NEXT:r1+r2+r3 in Album"), sent.map { it.toString() })
        assertEquals("r2", sent[0].startAt)
        assertNull(sent[1].startAt)
    }

    @Test
    fun `a play the app itself starts stays on the phone even with a target chosen`() = runTest(dispatcher) {
        val q = queue().sendingToATarget()

        q.placeAll(PlayPlacement.NOW, run, local = true)
        advanceUntilIdle()

        assertTrue("sent: $sent", sent.isEmpty())
        assertEquals("r1", q.playing())
    }

    @Test
    fun `playHere keeps meaning the same thing for each queue mode`() = runTest(dispatcher) {
        val q = queue().startedWith("now", "x")
        advanceUntilIdle()

        q.playHere(run, QueueMode.NEXT, null, null)
        advanceUntilIdle()
        assertEquals(listOf("now", "r1", "r2", "r3", "x"), q.ids())
        assertEquals("now", q.playing())

        q.playHere(listOf(podcast("e1")), QueueMode.END, null, null)
        advanceUntilIdle()
        assertEquals(listOf("now", "r1", "r2", "r3", "x", "e1"), q.ids())

        q.playHere(listOf(podcast("p1")), QueueMode.PLAY, null, null)
        advanceUntilIdle()
        assertEquals("p1", q.playing())
    }
}
