package com.dewijones92.totum.queue

import com.dewijones92.totum.common.HttpUrl
import com.dewijones92.totum.data.download.fake.FakeDownloadManager
import com.dewijones92.totum.data.history.fake.InMemoryPlayHistoryStore
import com.dewijones92.totum.data.playlist.fake.InMemoryLocalPlaylistStore
import com.dewijones92.totum.data.queue.QueueSnapshot
import com.dewijones92.totum.domain.MediaItem
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.PlayHandle
import com.dewijones92.totum.domain.PlayableItem
import com.dewijones92.totum.domain.SourceId
import com.dewijones92.totum.jobs.InMemoryLastRunStore
import com.dewijones92.totum.jobs.LastRuns
import com.dewijones92.totum.stars.STARRED_PLAYLIST
import com.dewijones92.totum.stars.STARRED_PLAYLIST_NAME
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.Instant
import kotlin.coroutines.EmptyCoroutineContext

@OptIn(ExperimentalCoroutinesApi::class)
class SavedRowsLearnTheirViewsTest {

    private val day = Instant.parse("2026-11-23T12:00:00Z")
    private val playlists = InMemoryLocalPlaylistStore()
    private val history = InMemoryPlayHistoryStore()
    private val asked = mutableListOf<String>()
    private val runStore = InMemoryLastRunStore()
    private var metered = false

    private fun video(id: String, views: String? = null, publishedAt: Instant? = day): PlayableItem {
        val link = HttpUrl.of("https://www.youtube.com/watch?v=$id")
        return PlayableItem(
            MediaItem(
                MediaItemId(id),
                SourceId("ytfeed"),
                "Video $id",
                publishedAt = publishedAt,
                duration = null,
                mediaUrl = link,
                viewsText = views,
            ),
            PlayHandle.Video(link),
        )
    }

    private fun episode(id: String) = PlayableItem(
        MediaItem(
            MediaItemId(id),
            SourceId("feed"),
            "Episode $id",
            publishedAt = null,
            duration = null,
            mediaUrl = HttpUrl.of("https://feeds.example.com/$id.mp3"),
        ),
        PlayHandle.Podcast(),
    )

    private fun TestScope.repair(answer: (String) -> WatchFacts?) = SharedMetadataRepair(
        MutableStateFlow(QueueSnapshot()),
        FakeDownloadManager(),
        { null },
        {},
        {},
        backgroundScope,
        now = { testScheduler.currentTime },
        factsOf = {
            asked += it.value
            answer(it.value)
        },
        io = EmptyCoroutineContext,
        saved = SavedRows(
            playlists,
            history,
            LastRuns(runStore) { testScheduler.currentTime },
            { metered },
            { testScheduler.currentTime },
        ),
    ).start()

    @Test
    fun `starred, playlist and History rows learn their views from one read each`() = runTest {
        playlists.ensure(STARRED_PLAYLIST, STARRED_PLAYLIST_NAME)
        playlists.addItem(STARRED_PLAYLIST, video("both", publishedAt = null))
        val road = playlists.create("Road")
        playlists.addItem(road, video("both", publishedAt = null))
        playlists.addItem(road, video("known", views = "7K views"))
        playlists.addItem(road, episode("ep"))
        history.record(video("played"))

        repair { WatchFacts(day, "24K views") }
        advanceTimeBy(ONE_MINUTE_MS + 1)
        runCurrent()

        assertEquals(setOf("both", "played"), asked.toSet())
        assertEquals(2, asked.size)
        val starred = playlists.observeItems(STARRED_PLAYLIST).first().single().item
        assertEquals("24K views" to day, starred.viewsText to starred.publishedAt)
        assertEquals(
            listOf("24K views", "7K views", null),
            playlists.observeItems(road).first().map { it.item.viewsText },
        )
        assertEquals(listOf("24K views"), history.observe().first().map { it.item.viewsText })
    }

    @Test
    fun `nothing is asked in the first minute, and a run asks about twenty rows however many lack views`() = runTest {
        val long = playlists.create("Long")
        repeat(500) { playlists.addItem(long, video("video-$it")) }

        repair { WatchFacts(day, "1K views") }
        advanceTimeBy(ONE_MINUTE_MS - 1)
        runCurrent()
        assertEquals(emptyList<String>(), asked)
        advanceTimeBy(ONE_DAY_MS)
        runCurrent()

        assertEquals(20, asked.size)
        assertEquals(20, asked.distinct().size)
        assertEquals(20, playlists.observeItems(long).first().count { it.item.viewsText != null })
    }

    @Test
    fun `a video that has gone is asked twice and then left alone`() = runTest {
        history.record(video("gone"))

        repair { null }
        advanceTimeBy(ONE_DAY_MS)
        runCurrent()

        assertEquals(listOf("gone", "gone"), asked)
    }

    @Test
    fun `the app started again the same day asks nothing, and a day later it asks again`() = runTest {
        val long = playlists.create("Long")
        repeat(50) { playlists.addItem(long, video("video-$it")) }
        repair { WatchFacts(day, "1K views") }
        advanceTimeBy(ONE_MINUTE_MS + 1)
        runCurrent()
        assertEquals(20, asked.size)

        repair { WatchFacts(day, "1K views") }
        advanceTimeBy(ONE_DAY_MS / 2)
        runCurrent()
        assertEquals(20, asked.size)

        advanceTimeBy(ONE_DAY_MS / 2)
        repair { WatchFacts(day, "1K views") }
        advanceTimeBy(ONE_MINUTE_MS + 1)
        runCurrent()
        assertEquals(40, asked.distinct().size)
    }

    @Test
    fun `on mobile data nothing is asked and the day is not used up`() = runTest {
        history.record(video("played"))
        metered = true
        repair { WatchFacts(day, "24K views") }
        advanceTimeBy(ONE_MINUTE_MS + 1)
        runCurrent()
        assertEquals(emptyList<String>(), asked)

        metered = false
        repair { WatchFacts(day, "24K views") }
        advanceTimeBy(ONE_MINUTE_MS + 1)
        runCurrent()
        assertEquals(listOf("played"), asked)
    }

    @Test
    fun `leaving Wi-Fi part-way stops the asking, and the second tries with it`() = runTest {
        val long = playlists.create("Long")
        repeat(10) { playlists.addItem(long, video("video-$it")) }

        repair {
            metered = asked.size == 3
            null
        }
        advanceTimeBy(ONE_DAY_MS)
        runCurrent()

        assertEquals(3, asked.size)
    }

    private companion object {
        const val ONE_MINUTE_MS = 60_000L
        const val ONE_DAY_MS = 86_400_000L
    }
}
