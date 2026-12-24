package com.dewijones92.totum.data.pictures

import com.dewijones92.totum.common.HttpUrl
import com.dewijones92.totum.data.queue.QueueEntry
import com.dewijones92.totum.data.queue.QueueSnapshot
import com.dewijones92.totum.domain.DownloadedMedia
import com.dewijones92.totum.domain.MediaItem
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.PhoneMediaIds
import com.dewijones92.totum.domain.PhoneMediaKind
import com.dewijones92.totum.domain.PlayHandle
import com.dewijones92.totum.domain.PlayableItem
import com.dewijones92.totum.domain.SourceId
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.Instant

class NeededPicturesTest {

    private val show = SourceId("show")

    private fun item(id: String, picture: String? = "https://pictures.example/$id.jpg") = PlayableItem(
        MediaItem(
            id = MediaItemId(id),
            sourceId = show,
            title = "An episode",
            publishedAt = null,
            duration = null,
            thumbnailUrl = picture?.let(HttpUrl::of),
        ),
        PlayHandle.Podcast(),
    )

    private fun held(item: PlayableItem) =
        DownloadedMedia(item, "/files/x", audioOnly = true, downloadedAt = Instant.ofEpochMilli(5))

    @Test
    fun `places in the queue are counted from what is playing`() {
        val rows = listOf("a", "b", "c").map { item(it) }
        val queue = QueueSnapshot(rows.map { QueueEntry(it) }, currentIndex = 1)

        val needed = neededPictures(rows.map(::held), queue, emptyMap())

        assertEquals(listOf(null, 0, 1), needed.map { it.queuePlace })
        assertEquals(listOf(5L, 5L, 5L), needed.map { it.downloadedAtMs })
    }

    @Test
    fun `an episode with no picture of its own needs its show's`() {
        val art = HttpUrl.of("https://pictures.example/show.jpg")

        val needed = neededPictures(listOf(held(item("a", picture = null))), QueueSnapshot(), mapOf(show to art))

        assertEquals(art.value, needed.single().url)
    }

    @Test
    fun `a file that was already on the phone needs none`() {
        val id = PhoneMediaIds.id(PhoneMediaKind.VIDEO, "12.abc").value

        val needed = neededPictures(listOf(held(item(id))), QueueSnapshot(), emptyMap())

        assertEquals(emptyList<NeededPicture>(), needed)
    }
}
