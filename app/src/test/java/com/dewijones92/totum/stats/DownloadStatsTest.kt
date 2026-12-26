package com.dewijones92.totum.stats

import com.dewijones92.totum.common.HttpUrl
import com.dewijones92.totum.data.download.fake.FakeDownloadManager
import com.dewijones92.totum.domain.DownloadedMedia
import com.dewijones92.totum.domain.MediaItem
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.PlayHandle
import com.dewijones92.totum.domain.PlayableItem
import com.dewijones92.totum.domain.SourceId
import com.dewijones92.totum.downloads.PendingDeleteStore
import com.dewijones92.totum.downloads.PendingDownloadDeletes
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class DownloadStatsTest {

    private val inner = FakeDownloadManager()
    private val counted = mutableListOf<String?>()
    private val log = object : StatsLog(null, CoroutineScope(Dispatchers.Unconfined)) {
        override fun record(event: StatEvent) {
            counted += (event as StatEvent.AppUse).detail
        }
    }

    private fun held(id: String) = DownloadedMedia(
        PlayableItem(
            MediaItem(MediaItemId(id), SourceId("ch"), id, publishedAt = null, duration = null),
            PlayHandle.Video(HttpUrl.of("https://youtube.com/watch?v=$id")),
        ),
        "/fake/$id.mp4",
        false,
    )

    private object NothingPending : PendingDeleteStore {
        override fun load() = emptySet<MediaItemId>()
        override fun save(ids: Set<MediaItemId>) = Unit
    }

    @Test
    fun `a delete that is undone does not count as another download`() = runTest {
        inner.place(held("old"))
        val deletes = PendingDownloadDeletes(inner, backgroundScope, NothingPending, { false }, undos = { _, _ -> })
        backgroundScope.launch { recordFinishedDownloads(deletes, log) }
        runCurrent()

        inner.place(held("new"))
        runCurrent()
        assertEquals(listOf<String?>("new"), counted)

        deletes.deleteSoon(MediaItemId("old"))
        runCurrent()
        deletes.undo(listOf(MediaItemId("old")), "undo")
        runCurrent()

        assertEquals(listOf<String?>("new"), counted)
    }
}
