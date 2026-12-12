package com.dewijones92.totum.notifications

import com.dewijones92.totum.common.HttpUrl
import com.dewijones92.totum.data.download.fake.FakeDownloadManager
import com.dewijones92.totum.data.history.fake.InMemoryPlayHistoryStore
import com.dewijones92.totum.data.moments.InMemoryMomentStore
import com.dewijones92.totum.data.moments.Moments
import com.dewijones92.totum.data.queue.QueueGroup
import com.dewijones92.totum.data.queue.fake.InMemoryQueueStore
import com.dewijones92.totum.data.sponsorblock.SkipSegmentSource
import com.dewijones92.totum.data.targets.QueueMode
import com.dewijones92.totum.domain.MediaItem
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.PlayHandle
import com.dewijones92.totum.domain.PlayableItem
import com.dewijones92.totum.domain.SourceId
import com.dewijones92.totum.downloads.DownloadChooser
import com.dewijones92.totum.downloads.home.HomeDownloads
import com.dewijones92.totum.downloads.home.NoHomeNotices
import com.dewijones92.totum.downloads.home.PhoneSide
import com.dewijones92.totum.innertube.history.fake.FakeYouTubeWatchHistory
import com.dewijones92.totum.operations.Operations
import com.dewijones92.totum.playback.ItemAction
import com.dewijones92.totum.playback.fake.FakePlaybackController
import com.dewijones92.totum.queue.PlaybackQueue
import com.dewijones92.totum.settings.DownloadChoice
import com.dewijones92.totum.settings.InMemoryAppPreferences
import com.dewijones92.totum.video.VideoPlaybackLauncher
import com.dewijones92.totum.video.VideoResolver
import com.dewijones92.totum.ytdlp.fake.FakeYtDlpEngine
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ItemNotificationActionsTest {

    private val dispatcher = StandardTestDispatcher()
    private val controller = FakePlaybackController()
    private val launcher = VideoPlaybackLauncher(
        VideoResolver(FakeYtDlpEngine(), SkipSegmentSource { emptyList() }),
        controller,
        FakeYouTubeWatchHistory(),
        InMemoryPlayHistoryStore(),
    )
    private val queue = PlaybackQueue(
        controller,
        launcher,
        CoroutineScope(dispatcher),
        InMemoryQueueStore(),
        clock = { 1_000L },
    )

    private fun podcast(id: String) = MediaItem(
        id = MediaItemId(id),
        sourceId = SourceId("feed"),
        title = "Title $id",
        publishedAt = null,
        duration = null,
        mediaUrl = HttpUrl.of("https://feeds.example.com/$id.mp3"),
    )

    private fun video(id: String) = podcast(id).copy(mediaUrl = HttpUrl.of("https://www.youtube.com/watch?v=$id"))

    private fun playable(id: String) = PlayableItem(podcast(id), PlayHandle.Podcast())

    private class Rig(
        scope: TestScope,
        val queue: PlaybackQueue,
        known: List<MediaItem>,
    ) {
        val prefs = InMemoryAppPreferences()
        val downloads = FakeDownloadManager()
        val home = HomeDownloads(
            null,
            PhoneSide({ null }, { emptyList() }, { true }),
            downloads,
            Operations(),
            NoHomeNotices,
            scope,
        )
        val chooser = DownloadChooser(prefs, downloads, scope, home, { false })
        val asked = mutableListOf<DownloadChooser.Ask>()
        val moments = Moments(InMemoryMomentStore(), { 5_000L }, { "m${counter++}" })
        val replies = mutableListOf<ItemActionReply>()
        private var counter = 0

        val actions = ItemNotificationActions(
            queue,
            chooser,
            moments,
            find = { ids -> ids.mapNotNull { id -> known.firstOrNull { it.id == id } } },
            momentLabel = { "Moment at ${it / 1_000}s" },
            reply = { replies += it },
        )

        init {
            scope.backgroundScope.launch(
                UnconfinedTestDispatcher(scope.testScheduler)
            ) { chooser.asks.collect { asked += it } }
        }
    }

    private fun TestScope.rig(vararg known: MediaItem) = Rig(this, queue, known.toList())

    private fun ids(vararg id: String) = id.map(::MediaItemId)

    private fun queued() = queue.state.value.entries.map { it.item.item.id.value }

    private suspend fun playingWith(playing: String, vararg rest: String) {
        queue.playNow(playable(playing))
        rest.forEach { queue.enqueue(playable(it)) }
    }

    @Test
    fun `play next puts the item straight after the one playing`() = runTest(dispatcher) {
        playingWith("now", "x")
        advanceUntilIdle()
        val rig = rig(podcast("a"))

        val reply = rig.actions.perform(ItemAction.PLAY_NEXT, ids("a"), 0, "the notification")
        advanceUntilIdle()

        assertEquals(listOf("now", "a", "x"), queued())
        assertTrue("replied $reply", reply is ItemActionReply.PlayingNext)
    }

    @Test
    fun `play next on a notification about several items takes all of them, in order`() = runTest(dispatcher) {
        playingWith("now", "x")
        advanceUntilIdle()
        val rig = rig(podcast("a"), podcast("b"), podcast("c"))

        rig.actions.perform(ItemAction.PLAY_NEXT, ids("a", "b", "c"), 0, "the downloads notification")
        advanceUntilIdle()

        assertEquals(listOf("now", "a", "b", "c", "x"), queued())
    }

    @Test
    fun `add puts every item at the end of the queue`() = runTest(dispatcher) {
        playingWith("now", "x")
        advanceUntilIdle()
        val rig = rig(podcast("a"), podcast("b"))

        val reply = rig.actions.perform(ItemAction.ADD_TO_QUEUE, ids("a", "b"), 0, "the downloads notification")
        advanceUntilIdle()

        assertEquals(listOf("now", "x", "a", "b"), queued())
        assertEquals(listOf("Title a", "Title b"), (reply as ItemActionReply.Added).items.map { it.title })
    }

    @Test
    fun `play next on an item that is already queued moves it up behind what is playing`() = runTest(dispatcher) {
        playingWith("now", "x", "y", "z")
        advanceUntilIdle()
        val rig = rig(podcast("z"), podcast("y"))

        rig.actions.perform(ItemAction.PLAY_NEXT, ids("z"), 0, "the notification")
        rig.actions.perform(ItemAction.PLAY_NEXT, ids("y"), 0, "the notification")
        advanceUntilIdle()

        assertEquals(listOf("now", "z", "y", "x"), queued())
    }

    @Test
    fun `adding the item that is already queued says it was not queued again`() = runTest(dispatcher) {
        playingWith("now", "x")
        advanceUntilIdle()
        val rig = rig(podcast("x"))

        val reply = rig.actions.perform(ItemAction.ADD_TO_QUEUE, ids("x"), 0, "the notification")
        advanceUntilIdle()

        assertEquals(listOf("now", "x"), queued())
        assertTrue("replied $reply", reply is ItemActionReply.NotQueued)
    }

    @Test
    fun `play next goes where the person chose to play, not onto the phone`() = runTest(dispatcher) {
        playingWith("now")
        advanceUntilIdle()
        val taken = mutableListOf<Pair<QueueMode, List<String>>>()
        queue.destination = com.dewijones92.totum.queue.QueueDestination { items, mode, _: QueueGroup?, _ ->
            taken += mode to items.map { it.item.id.value }
            true
        }
        val rig = rig(podcast("a"))

        rig.actions.perform(ItemAction.PLAY_NEXT, ids("a"), 0, "the notification")
        advanceUntilIdle()

        assertEquals(listOf(QueueMode.NEXT to listOf("a")), taken)
        assertEquals(listOf("now"), queued())
    }

    @Test
    fun `an id nothing can find does nothing and says so`() = runTest(dispatcher) {
        playingWith("now")
        advanceUntilIdle()
        val rig = rig()

        val reply = rig.actions.perform(ItemAction.PLAY_NEXT, ids("gone"), 0, "the notification")
        advanceUntilIdle()

        assertEquals(ItemActionReply.NothingFound, reply)
        assertEquals(listOf("now"), queued())
    }

    @Test
    fun `download uses the remembered choice and never asks`() = runTest(dispatcher) {
        val rig = rig(video("v1"))
        rig.prefs.setDownloadChoice(DownloadChoice.Video(720))

        val reply = rig.actions.perform(ItemAction.DOWNLOAD, ids("v1"), 0, "the notification")
        advanceUntilIdle()

        assertTrue(rig.asked.isEmpty())
        assertEquals(listOf<Int?>(720), rig.downloads.requestedHeights)
        assertTrue("replied $reply", reply is ItemActionReply.Downloading)
    }

    @Test
    fun `download with nothing remembered takes the sound, and still never asks`() = runTest(dispatcher) {
        val rig = rig(video("v1"))

        rig.actions.perform(ItemAction.DOWNLOAD, ids("v1"), 0, "the notification")
        advanceUntilIdle()

        assertTrue("a notification cannot host the question", rig.asked.isEmpty())
        assertEquals(listOf(MediaItemId("v1") to true), rig.downloads.requested)
    }

    @Test
    fun `download on a notification about several items starts all of them`() = runTest(dispatcher) {
        val rig = rig(podcast("a"), podcast("b"), video("c"))

        rig.actions.perform(ItemAction.DOWNLOAD, ids("a", "b", "c"), 0, "the downloads notification")
        advanceUntilIdle()

        assertTrue(rig.asked.isEmpty())
        assertEquals(listOf("a", "b", "c"), rig.downloads.requested.map { it.first.value })
    }

    @Test
    fun `saving a moment keeps the item and the position the notification was showing`() = runTest(dispatcher) {
        val rig = rig(podcast("a"))

        val reply = rig.actions.perform(ItemAction.SAVE_MOMENT, ids("a"), 754_000, "the notification")

        val held = rig.moments.of(MediaItemId("a")).single()
        assertEquals(754_000L, held.positionMs)
        assertEquals("Moment at 754s", held.label)
        assertTrue("replied $reply", reply is ItemActionReply.MomentSaved)
    }

    @Test
    fun `a second tap on the same second is the same moment`() = runTest(dispatcher) {
        val rig = rig(podcast("a"))
        rig.actions.perform(ItemAction.SAVE_MOMENT, ids("a"), 754_000, "the notification")

        val reply = rig.actions.perform(ItemAction.SAVE_MOMENT, ids("a"), 754_900, "the notification")

        assertEquals(1, rig.moments.all.value.size)
        assertTrue("replied $reply", reply is ItemActionReply.MomentAlreadyHeld)
    }

    @Test
    fun `every reply is handed to the caller as well as returned`() = runTest(dispatcher) {
        val rig = rig(podcast("a"))

        val reply = rig.actions.perform(ItemAction.SAVE_MOMENT, ids("a"), 1_000, "the notification")

        assertEquals(listOf(reply), rig.replies)
    }
}
