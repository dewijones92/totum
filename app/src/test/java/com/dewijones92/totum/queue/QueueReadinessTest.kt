package com.dewijones92.totum.queue

import com.dewijones92.totum.common.HttpUrl
import com.dewijones92.totum.data.queue.QueueEntry
import com.dewijones92.totum.domain.MediaItem
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.OfflineReadiness
import com.dewijones92.totum.domain.PhoneMediaIds
import com.dewijones92.totum.domain.PhoneMediaKind
import com.dewijones92.totum.domain.PlayHandle
import com.dewijones92.totum.domain.PlayableItem
import com.dewijones92.totum.domain.SourceId
import org.junit.Assert.assertEquals
import org.junit.Test

class QueueReadinessTest {

    private fun entry(id: MediaItemId, handle: PlayHandle, address: String? = null) = QueueEntry(
        PlayableItem(
            MediaItem(
                id = id,
                sourceId = SourceId("feed"),
                title = id.value,
                publishedAt = null,
                duration = null,
                mediaUrl = address?.let(HttpUrl::of),
            ),
            handle,
        ),
    )

    private val episode = entry(MediaItemId("ep-1"), PlayHandle.Podcast(), "https://example.test/1.mp3")
    private val phoneSound =
        entry(PhoneMediaIds.id(PhoneMediaKind.AUDIO, "7"), PlayHandle.Podcast(localPath = "content://media/7"))
    private val phoneVideo =
        entry(PhoneMediaIds.id(PhoneMediaKind.VIDEO, "8"), PlayHandle.LocalVideo("content://media/8"))
    private val elsewhere =
        entry(MediaItemId("bbc:x"), PlayHandle.External(HttpUrl.of("https://www.bbc.co.uk/iplayer/episode/x")))

    @Test
    fun `phone files are ready, a stream that opens elsewhere is apart, and an episode is still to fetch`() {
        val readiness = queueReadiness(listOf(episode, phoneSound, phoneVideo, elsewhere), emptyMap()) { true }

        assertEquals(
            OfflineReadiness(ready = 2, downloading = 0, waiting = 1, unavailableOffline = 0, streamOnly = 1),
            readiness,
        )
        assertEquals(3, readiness.total)
    }

    @Test
    fun `an episode nothing fetches by itself is not taken for a stream`() {
        val readiness = queueReadiness(listOf(episode, elsewhere), emptyMap()) { false }

        assertEquals(1, readiness.notAutomatic)
        assertEquals(1, readiness.streamOnly)
    }
}
