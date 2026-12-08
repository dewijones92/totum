package com.dewijones92.totum.queue

import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.common.HttpUrl
import com.dewijones92.totum.data.download.fake.FakeDownloadManager
import com.dewijones92.totum.data.jellyfin.JellyfinItem
import com.dewijones92.totum.data.jellyfin.JellyfinKind
import com.dewijones92.totum.data.jellyfin.toPlayable
import com.dewijones92.totum.data.queue.QueueEntry
import com.dewijones92.totum.data.queue.QueueSnapshot
import com.dewijones92.totum.data.torrent.hasAudioOnlyFetch
import com.dewijones92.totum.domain.MediaItem
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.PlayHandle
import com.dewijones92.totum.domain.PlayableItem
import com.dewijones92.totum.domain.SourceId
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class QueueAutoDownloaderJellyfinTest {

    private val dispatcher = StandardTestDispatcher()
    private val downloads = FakeDownloadManager()
    private val queue = MutableStateFlow(QueueSnapshot())

    private val film = JellyfinItem(
        id = "94effbb4000000000000000000000001",
        name = "Heat",
        kind = JellyfinKind.MOVIE,
        year = 1995,
        runtimeMs = 170 * 60_000L,
        container = "mkv",
    ).toPlayable(HttpUrl.of("https://totum.example/fetch/jellyfin/stream/94effbb4000000000000000000000001.mkv"))

    private fun feedEntry(id: String) = QueueEntry(
        PlayableItem(
            MediaItem(
                id = MediaItemId(id),
                sourceId = SourceId("feed"),
                title = id,
                publishedAt = null,
                duration = null,
                mediaUrl = HttpUrl.of("https://example.com/$id.mp3"),
            ),
            PlayHandle.Podcast(),
        ),
    )

    private fun downloader() = QueueAutoDownloader(
        queue = queue,
        downloads = downloads,
        scope = CoroutineScope(dispatcher),
        isEnabled = { true },
        isAllowedOnThisNetwork = { true },
        fetchesAudioOnly = { it.hasAudioOnlyFetch },
    )

    @Test
    fun `a queued Jellyfin film is never fetched to the phone, while an ordinary item still is`() =
        runTest(dispatcher) {
            downloader().start()

            queue.value = QueueSnapshot(listOf(QueueEntry(film), feedEntry("episode")))
            advanceUntilIdle()

            assertEquals(listOf("episode"), downloads.requested.map { it.first.value })
        }

    @Test
    fun `the skip names the item and says a film kept on the home server is not fetched by itself`() = runTest(
        dispatcher
    ) {
        val lines = mutableListOf<String>()
        val previous = Diag.sink
        Diag.sink = Diag.Sink { _, _, message, _ -> if (film.item.title in message) lines += message }
        try {
            downloader().start()
            queue.value = QueueSnapshot(listOf(QueueEntry(film)))
            advanceUntilIdle()
        } finally {
            Diag.sink = previous
        }

        assertTrue(lines.toString(), lines.any { "home server" in it })
    }
}
