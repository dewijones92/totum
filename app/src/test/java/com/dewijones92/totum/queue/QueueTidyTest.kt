package com.dewijones92.totum.queue

import com.dewijones92.totum.common.HttpUrl
import com.dewijones92.totum.data.backup.toBackup
import com.dewijones92.totum.data.download.DownloadManager
import com.dewijones92.totum.data.download.clearFailed
import com.dewijones92.totum.data.download.fake.FakeDownloadManager
import com.dewijones92.totum.data.history.fake.InMemoryPlayHistoryStore
import com.dewijones92.totum.data.home.HomeJob
import com.dewijones92.totum.data.home.HomeJobState
import com.dewijones92.totum.data.queue.QueueEntry
import com.dewijones92.totum.data.queue.QueueGroup
import com.dewijones92.totum.data.queue.QueueSnapshot
import com.dewijones92.totum.data.queue.fake.InMemoryQueueStore
import com.dewijones92.totum.data.sponsorblock.SkipSegmentSource
import com.dewijones92.totum.domain.BYTES_PER_MB
import com.dewijones92.totum.domain.MediaContentKind
import com.dewijones92.totum.domain.MediaItem
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.PlayHandle
import com.dewijones92.totum.domain.PlayState
import com.dewijones92.totum.domain.PlayableItem
import com.dewijones92.totum.domain.SourceId
import com.dewijones92.totum.downloads.home.DeletesAtHomeToo
import com.dewijones92.totum.downloads.home.FakeHomeApi
import com.dewijones92.totum.downloads.home.HomeDownloads
import com.dewijones92.totum.downloads.home.HomeNotices
import com.dewijones92.totum.downloads.home.Pacing
import com.dewijones92.totum.downloads.home.PhoneSide
import com.dewijones92.totum.downloads.home.fetchSmallerCopy
import com.dewijones92.totum.innertube.history.fake.FakeYouTubeWatchHistory
import com.dewijones92.totum.operations.Operations
import com.dewijones92.totum.playback.Chosen
import com.dewijones92.totum.playback.PlaybackProgressStore
import com.dewijones92.totum.playback.fake.FakePlaybackController
import com.dewijones92.totum.video.VideoPlaybackLauncher
import com.dewijones92.totum.video.VideoResolver
import com.dewijones92.totum.ytdlp.fake.FakeYtDlpEngine
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class QueueTidyTest {

    private val dispatcher = StandardTestDispatcher()
    private val day = 86_400_000L
    private val now = 100 * day

    private class Progress : PlaybackProgressStore {
        val states = MutableStateFlow<Map<MediaItemId, PlayState>>(emptyMap())
        val savedAt = mutableMapOf<MediaItemId, Long>()

        fun played(id: String, daysAgo: Long?, now: Long, day: Long) {
            states.value += MediaItemId(id) to PlayState.Played
            if (daysAgo != null) savedAt[MediaItemId(id)] = now - daysAgo * day
        }

        override suspend fun resumePositionMs(itemId: MediaItemId): Long? = null
        override suspend fun lastSavedAtEpochMs(itemId: MediaItemId): Long? = savedAt[itemId]
        override suspend fun playState(itemId: MediaItemId): PlayState = states.value[itemId] ?: PlayState.Unplayed
        override suspend fun save(itemId: MediaItemId, positionMs: Long, durationMs: Long?, chosen: Chosen) = Unit
        override fun observeStates(): Flow<Map<MediaItemId, PlayState>> = states
        override suspend fun setPlayed(itemId: MediaItemId, played: Boolean) = Unit
        override suspend fun restore(itemId: MediaItemId, state: PlayState, savedAtEpochMs: Long) = true
    }

    private val controller = FakePlaybackController()
    private val queue = PlaybackQueue(
        controller,
        VideoPlaybackLauncher(
            VideoResolver(FakeYtDlpEngine(), SkipSegmentSource { emptyList() }),
            controller,
            FakeYouTubeWatchHistory(),
            InMemoryPlayHistoryStore(),
        ),
        CoroutineScope(dispatcher),
        InMemoryQueueStore(),
    )
    private val progress = Progress()
    private val downloads = FakeDownloadManager()
    private var locked = emptySet<MediaItemId>()
    private var clock = now
    private val undoStore = TidyUndoStore(null, { clock })
    private val sizes = mutableMapOf<String, Long>()

    private val tidy = QueueTidy(
        queue,
        progress,
        downloads,
        { locked },
        { now },
        undoStore,
        sizeOf = { path -> sizes[path] ?: DEFAULT_SIZE },
    )

    private val mb = BYTES_PER_MB
    private val window = TidyUndoStore.UNDO_WINDOW_MS

    private suspend fun downloaded(
        id: String,
        megabytes: Long = 10,
        kind: MediaContentKind = MediaContentKind.STANDARD,
    ) {
        sizes["/fake/$id.media"] = megabytes * mb
        downloads.download(episode(id, kind))
    }

    private suspend fun downloadedIds() = downloads.observeDownloaded().first().map { it.item.id.value }.sorted()

    private fun said(only: String? = "tidy", block: () -> Unit): List<String> {
        val lines = mutableListOf<String>()
        val previous = com.dewijones92.totum.common.Diag.sink
        com.dewijones92.totum.common.Diag.sink = com.dewijones92.totum.common.Diag.Sink { _, tag, message, _ ->
            if (only == null || tag == only) lines += "[$tag] $message"
        }
        try {
            block()
        } finally {
            com.dewijones92.totum.common.Diag.sink = previous
        }
        return lines
    }

    private companion object {
        const val DEFAULT_SIZE = 1_000L
    }

    private fun episode(id: String, kind: MediaContentKind = MediaContentKind.STANDARD) = PlayableItem(
        MediaItem(
            id = MediaItemId(id),
            sourceId = SourceId("feed"),
            title = "Episode $id",
            publishedAt = null,
            duration = null,
            mediaUrl = HttpUrl.of("https://feeds.example.com/$id.mp3"),
            contentKind = kind,
        ),
        PlayHandle.Podcast(),
    )

    private suspend fun TestScope.queued(vararg ids: String, group: QueueGroup? = null) {
        ids.forEach { queue.enqueue(episode(it), group) }
        advanceUntilIdle()
    }

    private fun ids() = queue.state.value.entries.map { it.item.item.id.value }

    @Test
    fun `played talk older than the age leaves the queue and the rest stays in order`() = runTest(dispatcher) {
        queued("old1", "fresh", "old2", "unplayed")
        progress.played("old1", daysAgo = 30, now, day)
        progress.played("old2", daysAgo = 15, now, day)
        progress.played("fresh", daysAgo = 3, now, day)

        val result = tidy.tidy(14, "test")
        advanceUntilIdle()

        assertEquals(QueueTidy.Result(2, 0), result)
        assertEquals(listOf("fresh", "unplayed"), ids())
        assertTrue(result.movedAnything)
    }

    @Test
    fun `an item played exactly at the cut-off leaves and one a moment newer stays`() = runTest(dispatcher) {
        queued("onTheLine", "justNewer")
        progress.played("onTheLine", daysAgo = 14, now, day)
        progress.played("justNewer", daysAgo = 14, now, day)
        progress.savedAt[MediaItemId("justNewer")] = now - 14 * day + 1

        tidy.tidy(14, "test")
        advanceUntilIdle()

        assertEquals(listOf("justNewer"), ids())
    }

    @Test
    fun `a finished item with no saved date is kept rather than guessed old`() = runTest(dispatcher) {
        queued("undated", "dated")
        progress.played("undated", daysAgo = null, now, day)
        progress.played("dated", daysAgo = 40, now, day)

        tidy.tidy(14, "test")
        advanceUntilIdle()

        assertEquals(listOf("undated"), ids())
    }

    @Test
    fun `music, locked, in progress and unplayed items are never tidied however old`() = runTest(dispatcher) {
        queue.enqueue(episode("song", MediaContentKind.MUSIC))
        queued("locked", "halfway", "never")
        progress.played("song", daysAgo = 90, now, day)
        progress.played("locked", daysAgo = 90, now, day)
        progress.states.value += MediaItemId("halfway") to PlayState.InProgress(1_000, 10_000)
        progress.savedAt[MediaItemId("halfway")] = now - 90 * day
        locked = setOf(MediaItemId("locked"))

        val result = tidy.tidy(14, "test")
        advanceUntilIdle()

        assertEquals(QueueTidy.Result(0, 0), result)
        assertFalse(result.movedAnything)
        assertEquals(listOf("song", "locked", "halfway", "never"), ids())
    }

    @Test
    fun `what is playing and the group it belongs to are kept even when finished and old`() = runTest(dispatcher) {
        val peep = QueueGroup("peep", "Pond Show")
        queued("a", "b", "c", group = peep)
        queued("outsider")
        queue.jumpTo(1)
        advanceUntilIdle()
        listOf("a", "b", "c", "outsider").forEach { progress.played(it, daysAgo = 60, now, day) }

        tidy.tidy(14, "test")
        advanceUntilIdle()

        assertEquals(listOf("a", "b", "c"), ids())
    }

    @Test
    fun `failed downloads are cleared and counted, finished ones are left`() = runTest(dispatcher) {
        queued("a")
        downloads.know(episode("bad1"))
        downloads.know(episode("bad2"))
        downloads.know(episode("good"))
        downloads.setFailed(MediaItemId("bad1"), "boom")
        downloads.setFailed(MediaItemId("bad2"), "boom")
        downloads.download(episode("good"))

        val result = tidy.tidy(14, "test")

        assertEquals(QueueTidy.Result(0, 2), result)
        assertTrue(result.movedAnything)
        assertEquals(listOf("good"), downloads.observeDownloaded().first().map { it.item.id.value })
    }

    @Test
    fun `undo puts every tidied item back in the slot it left`() = runTest(dispatcher) {
        queued("a", "b", "c", "d", "e")
        progress.played("b", daysAgo = 30, now, day)
        progress.played("d", daysAgo = 30, now, day)
        tidy.tidy(14, "test")
        advanceUntilIdle()
        assertEquals(listOf("a", "c", "e"), ids())

        val back = tidy.undo("test").restored
        advanceUntilIdle()

        assertEquals(2, back)
        assertEquals(listOf("a", "b", "c", "d", "e"), ids())
    }

    @Test
    fun `undo twice brings nothing back the second time`() = runTest(dispatcher) {
        queued("a", "b")
        progress.played("a", daysAgo = 30, now, day)
        tidy.tidy(14, "test")
        advanceUntilIdle()

        assertEquals(1, tidy.undo("first").restored)
        advanceUntilIdle()
        assertEquals(0, tidy.undo("second").restored)
        assertEquals(listOf("a", "b"), ids())
    }

    @Test
    fun `an item queued again since is left alone by undo and nothing is duplicated`() = runTest(dispatcher) {
        queued("a", "b")
        progress.played("a", daysAgo = 30, now, day)
        tidy.tidy(14, "test")
        advanceUntilIdle()
        queue.enqueue(episode("a"))
        advanceUntilIdle()

        tidy.undo("test")
        advanceUntilIdle()

        assertEquals(listOf("b", "a"), ids())
    }

    @Test
    fun `a run that tidies nothing does not forget an earlier batch that can still be undone`() = runTest(dispatcher) {
        queued("a", "b")
        progress.played("a", daysAgo = 30, now, day)
        tidy.tidy(14, "first")
        advanceUntilIdle()

        tidy.tidy(14, "second")

        assertEquals(1, tidy.undo("test").restored)
    }

    @Test
    fun `forgetting the undo means nothing comes back`() = runTest(dispatcher) {
        queued("a", "b")
        progress.played("a", daysAgo = 30, now, day)
        tidy.tidy(14, "test")
        advanceUntilIdle()

        tidy.forgetUndo("swiped away")

        assertEquals(0, tidy.undo("test").restored)
        assertEquals(listOf("b"), ids())
    }

    @Test
    fun `the download of a played item that left the queue is freed only after the undo window`() =
        runTest(dispatcher) {
            queued("old", "keep")
            progress.played("old", daysAgo = 30, now, day)
            downloaded("old", megabytes = 40)
            downloaded("keep", megabytes = 5)

            val result = tidy.tidy(14, "test")
            advanceUntilIdle()

            assertEquals(1, result.downloadsToFree)
            assertEquals(40 * mb, result.bytesToFree)
            assertTrue(result.movedAnything)
            assertEquals(listOf("keep", "old"), downloadedIds())

            clock += window - 1
            assertEquals(0, tidy.commitFrees("too early"))
            assertEquals(listOf("keep", "old"), downloadedIds())

            clock += 1
            assertEquals(1, tidy.commitFrees("window over"))
            assertEquals(listOf("keep"), downloadedIds())
            assertEquals(0, tidy.commitFrees("again"))
        }

    @Test
    fun `a played download that is not in the queue at all is freed too, with nothing leaving the queue`() =
        runTest(dispatcher) {
            progress.played("gone", daysAgo = 90, now, day)
            downloaded("gone", megabytes = 25)
            downloaded("unplayed", megabytes = 25)

            val result = tidy.tidy(14, "test")

            assertEquals(QueueTidy.Result(0, 0, downloadsToFree = 1, bytesToFree = 25 * mb), result)
            clock += window
            assertEquals(1, tidy.commitFrees("window over"))
            assertEquals(listOf("unplayed"), downloadedIds())
        }

    @Test
    fun `a locked, music, playing-group, queued or unplayed download survives the tidy`() = runTest(dispatcher) {
        val peep = QueueGroup("peep", "Pond Show")
        queued("a", "b", group = peep)
        queued("queuedPlayed")
        queue.jumpTo(0)
        advanceUntilIdle()
        listOf("a", "b", "locked", "song", "victim").forEach { progress.played(it, 60, now, day) }
        progress.played("queuedPlayed", daysAgo = 1, now, day)
        locked = setOf(MediaItemId("locked"))
        listOf("a", "b", "queuedPlayed", "locked", "unplayed", "victim").forEach { downloaded(it) }
        downloaded("song", kind = MediaContentKind.MUSIC)

        val result = tidy.tidy(14, "test")
        advanceUntilIdle()
        clock += window
        tidy.commitFrees("window over")

        assertEquals(1, result.downloadsToFree)
        assertEquals(listOf("a", "b", "locked", "queuedPlayed", "song", "unplayed"), downloadedIds())
    }

    @Test
    fun `undo puts the items back and keeps their downloads`() = runTest(dispatcher) {
        queued("a", "b")
        progress.played("a", daysAgo = 30, now, day)
        downloaded("a")
        progress.played("gone", daysAgo = 30, now, day)
        downloaded("gone")
        tidy.tidy(14, "test")
        advanceUntilIdle()

        val undone = tidy.undo("test")
        advanceUntilIdle()
        clock += window

        assertEquals(QueueTidy.Undone(restored = 1, kept = 2), undone)
        assertEquals(listOf("a", "b"), ids())
        assertEquals(0, tidy.commitFrees("window over"))
        assertEquals(listOf("a", "gone"), downloadedIds())
    }

    @Test
    fun `swiping the notification away stops the undo but the downloads are still freed when due`() =
        runTest(dispatcher) {
            queued("a")
            progress.played("a", daysAgo = 30, now, day)
            downloaded("a")
            tidy.tidy(14, "test")
            advanceUntilIdle()

            tidy.forgetUndo("swiped")
            clock += window

            assertEquals(QueueTidy.Undone(0, 0), tidy.undo("late"))
            assertEquals(1, tidy.commitFrees("window over"))
            assertEquals(emptyList<String>(), downloadedIds())
        }

    @Test
    fun `what changed during the window is judged again before anything is deleted`() = runTest(dispatcher) {
        queued("old")
        listOf("requeued", "nowLocked", "playedAgain", "stillFree").forEach {
            progress.played(it, daysAgo = 30, now, day)
            downloaded(it)
        }
        progress.played("old", daysAgo = 30, now, day)
        downloaded("old")
        tidy.tidy(14, "test")
        advanceUntilIdle()

        queue.enqueue(episode("requeued"))
        advanceUntilIdle()
        locked = setOf(MediaItemId("nowLocked"))
        progress.states.value += MediaItemId("playedAgain") to PlayState.Unplayed
        clock += window

        assertEquals(2, tidy.commitFrees("window over"))
        assertEquals(listOf("nowLocked", "playedAgain", "requeued"), downloadedIds())
    }

    @Test
    fun `every freed download is logged with its id, size and reason, and the total`() = runTest(dispatcher) {
        progress.played("one", daysAgo = 30, now, day)
        progress.played("two", daysAgo = 30, now, day)
        downloaded("one", megabytes = 10)
        downloaded("two", megabytes = 30)
        tidy.tidy(14, "test")
        clock += window

        val lines = said { kotlinx.coroutines.runBlocking { tidy.commitFrees("window over") } }

        val one = lines.single { "one" in it && "frees" in it }
        assertTrue(one, "10\u00A0MB" in one && "played and no longer in the queue" in one)
        val total = lines.single { "freed" in it && "total" in it }
        assertTrue(total, "2 download(s)" in total && "40\u00A0MB" in total)
    }

    private class QuietNotices : HomeNotices {
        override fun started(title: String) = Unit
        override fun ready(title: String) = Unit
        override fun refused(title: String, why: String) = Unit
        override fun problem(key: String, text: String) = Unit
        override fun noRoomOnPhone(title: String, needsBytes: Long, hasBytes: Long) = Unit
    }

    private fun TestScope.homeWith(api: FakeHomeApi) = HomeDownloads(
        api,
        PhoneSide({ null }, { emptyList() }, { false }),
        downloads,
        Operations(),
        QuietNotices(),
        backgroundScope,
        Pacing(pollMs = 1_000, idleMs = 600_000),
    )

    private suspend fun TestScope.listedAtHome(api: FakeHomeApi, home: HomeDownloads, id: String) {
        api.listed = listOf(
            HomeJob(id, episode(id).toBackup(), HomeJobState.DONE, audioOnly = false, bytes = 5, totalBytes = 10),
        )
        home.refresh("test")
        advanceUntilIdle()
    }

    @Test
    fun `a delete by hand cancels the copy at home too, which is what a tidy free must not do`() =
        runTest(dispatcher) {
            val api = FakeHomeApi()
            val home = homeWith(api)
            downloaded("gone")
            listedAtHome(api, home, "gone")

            DeletesAtHomeToo(downloads) { home }.delete(MediaItemId("gone"))
            testScheduler.runCurrent()

            assertEquals(listOf("gone"), api.cancelled)
        }

    @Test
    fun `no way of clearing a failed phone copy reaches the file at home`() = runTest(dispatcher) {
        val tidyOrClearAll: suspend (DownloadManager) -> Unit = { it.clearFailed("test") }
        val dismissedOnItsRow: suspend (DownloadManager) -> Unit = { it.delete(MediaItemId("film")) }
        val deletedWithAnUndo: suspend (DownloadManager) -> Unit = { it.deleteSoon(MediaItemId("film")) }
        listOf(tidyOrClearAll, dismissedOnItsRow, deletedWithAnUndo).forEachIndexed { way, clear ->
            val api = FakeHomeApi()
            val home = homeWith(api)
            downloads.know(episode("film"))
            downloads.setFailed(MediaItemId("film"), "timed out")
            listedAtHome(api, home, "film")

            clear(DeletesAtHomeToo(downloads) { home })
            testScheduler.runCurrent()

            assertEquals("way $way", emptyList<String>(), api.cancelled)
            assertNull("way $way", downloads.observeDownloads().first()[MediaItemId("film")])
        }
    }

    @Test
    fun `a smaller copy for a phone that cannot show the picture leaves the file at home`() = runTest(dispatcher) {
        val api = FakeHomeApi()
        val home = homeWith(api)
        downloaded("film")
        listedAtHome(api, home, "film")

        DeletesAtHomeToo(downloads) { home }.fetchSmallerCopy(episode("film"), maxHeight = 1080)
        testScheduler.runCurrent()

        assertEquals(emptyList<String>(), api.cancelled)
        assertEquals(MediaItemId("film") to false, downloads.requested.last())
        assertEquals("the copy held stays until it lands", MediaItemId("film") to false, downloads.replaced.last())
        assertEquals(1080, downloads.requestedHeights.last())
    }

    @Test
    fun `a tidy free deletes the phone's copy and leaves the copy at home`() = runTest(dispatcher) {
        val api = FakeHomeApi()
        val home = homeWith(api)
        val tidyWithHome = QueueTidy(
            queue,
            progress,
            DeletesAtHomeToo(downloads) { home },
            { locked },
            { now },
            undoStore,
            sizeOf = { path -> sizes[path] ?: DEFAULT_SIZE },
        )
        progress.played("gone", daysAgo = 90, now, day)
        downloaded("gone")
        listedAtHome(api, home, "gone")
        tidyWithHome.tidy(14, "test")
        clock += window

        val lines = said { kotlinx.coroutines.runBlocking { tidyWithHome.commitFrees("window over") } }
        testScheduler.runCurrent()

        assertEquals(emptyList<String>(), downloadedIds())
        assertEquals("the Pi's copy is how other devices play it", emptyList<String>(), api.cancelled)
        val freed = lines.single { "frees gone" in it }
        assertTrue(freed, "home=kept" in freed)
    }

    private fun entry(id: String, group: QueueGroup? = null, kind: MediaContentKind = MediaContentKind.STANDARD) =
        QueueEntry(episode(id, kind), group)

    private fun snapshot(vararg entries: QueueEntry, at: Int = -1) = QueueSnapshot(entries.toList(), at)

    @Test
    fun `each rule has its own reason and they apply in a fixed order`() {
        val g = QueueGroup("g", "G")
        val states = mapOf(
            MediaItemId("done") to PlayState.Played,
            MediaItemId("song") to PlayState.Played,
            MediaItemId("lock") to PlayState.Played,
            MediaItemId("playing") to PlayState.Played,
            MediaItemId("mate") to PlayState.Played,
        )
        val queue = snapshot(
            entry("playing", g),
            entry("mate", g),
            entry("done"),
            entry("song", kind = MediaContentKind.MUSIC),
            entry("lock"),
            entry("fresh"),
            at = 0,
        )
        val lockedIds = setOf(MediaItemId("lock"), MediaItemId("song"))
        fun reason(
            id: String
        ) = tidyKeepReason(queue.entries.first { it.item.item.id.value == id }, queue, states, lockedIds)

        assertEquals(TidyKeep.PLAYING, reason("playing"))
        assertEquals(TidyKeep.PLAYING_GROUP, reason("mate"))
        assertNull(reason("done"))
        assertEquals("music wins over locked", TidyKeep.MUSIC, reason("song"))
        assertEquals(TidyKeep.LOCKED, reason("lock"))
        assertEquals(TidyKeep.NOT_FINISHED, reason("fresh"))
    }

    @Test
    fun `with nothing playing no group is treated as the playing group`() {
        val g = QueueGroup("g", "G")
        val states = mapOf(MediaItemId("a") to PlayState.Played)
        val queue = snapshot(entry("a", g), at = -1)

        assertNull(tidyKeepReason(queue.entries.single(), queue, states, emptySet()))
    }
}
