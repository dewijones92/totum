package com.dewijones92.totum.queue

import com.dewijones92.totum.common.HttpUrl
import com.dewijones92.totum.data.download.fake.FakeDownloadManager
import com.dewijones92.totum.data.queue.QueueEntry
import com.dewijones92.totum.data.queue.QueueSnapshot
import com.dewijones92.totum.domain.MediaContentKind
import com.dewijones92.totum.domain.MediaItem
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.PlayHandle
import com.dewijones92.totum.domain.PlayableItem
import com.dewijones92.totum.domain.SourceId
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.coroutines.EmptyCoroutineContext

@OptIn(ExperimentalCoroutinesApi::class)
class AlbumTracksLearnTheirArtistTest {
    private val url = HttpUrl.of("https://www.youtube.com/watch?v=4kKd9-vCPts")

    private fun albumTrack(id: String) = PlayableItem(
        MediaItem(
            id = MediaItemId(id),
            sourceId = SourceId("music:album:MPREb_a"),
            title = "Track $id",
            publishedAt = null,
            duration = null,
            mediaUrl = url,
            contentKind = MediaContentKind.MUSIC,
        ),
        PlayHandle.Video(url),
    )

    @Test
    fun `a queued and a downloaded album track that name nobody both learn their artist`() = runTest {
        val queued = albumTrack("queued00001")
        val saved = albumTrack("saved000001")
        val downloads = FakeDownloadManager()
        downloads.download(saved, audioOnly = true)
        val learned = mutableListOf<MediaItem>()
        SharedMetadataRepair(
            MutableStateFlow(QueueSnapshot(entries = listOf(QueueEntry(queued)))),
            downloads,
            { null },
            learned::add,
            {},
            backgroundScope,
            io = EmptyCoroutineContext,
            artistOf = { "Nora Simmons" },
        ).start()
        runCurrent()

        assertEquals(
            setOf("queued00001" to "Nora Simmons", "saved000001" to "Nora Simmons"),
            learned.map { it.id.value to it.author }.toSet(),
        )
        assertEquals("Nora Simmons", downloads.observeRecords().first().single().item.item.author)
    }

    @Test
    fun `an artist nobody can name is asked for twice, then left alone`() = runTest {
        val asked = mutableListOf<Long>()
        val learned = mutableListOf<MediaItem>()
        SharedMetadataRepair(
            MutableStateFlow(QueueSnapshot(entries = listOf(QueueEntry(albumTrack("nobody00001"))))),
            FakeDownloadManager(),
            { null },
            learned::add,
            {},
            backgroundScope,
            io = EmptyCoroutineContext,
            retryDelayMs = 1_000,
            now = { testScheduler.currentTime },
            artistOf = {
                asked += testScheduler.currentTime
                null
            },
        ).start()
        runCurrent()
        advanceTimeBy(1_000_000)
        runCurrent()

        assertEquals(listOf(0L, 1_000L), asked)
        assertTrue(learned.isEmpty())
    }
}
