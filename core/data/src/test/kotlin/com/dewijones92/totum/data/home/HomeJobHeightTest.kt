package com.dewijones92.totum.data.home

import com.dewijones92.totum.common.HttpUrl
import com.dewijones92.totum.data.ask.AskJson
import com.dewijones92.totum.data.backup.BackupItem
import com.dewijones92.totum.data.backup.toBackup
import com.dewijones92.totum.domain.MediaItem
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.PlayHandle
import com.dewijones92.totum.domain.PlayableItem
import com.dewijones92.totum.domain.SourceId
import kotlinx.serialization.Serializable
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class HomeJobHeightTest {

    private val film: BackupItem = PlayableItem(
        MediaItem(
            MediaItemId("torrent:abc:1"),
            SourceId("torrent"),
            "A film",
            publishedAt = null,
            duration = null,
            mediaUrl = HttpUrl.of("https://totum.home/ts/stream/film.mkv"),
        ),
        PlayHandle.Podcast(),
    ).toBackup()

    @Serializable
    private data class HomeJobAsItWasBeforeHeight(
        val id: String,
        val item: BackupItem,
        val state: HomeJobState,
        val audioOnly: Boolean,
        val bytes: Long = 0,
        val totalBytes: Long? = null,
        val error: String? = null,
        val retry: HomeRetry? = null,
        val queuedAtEpochMs: Long? = null,
        val finishedAtEpochMs: Long? = null,
    )

    @Test
    fun `a job from an old Pi, with no height, reads as having none`() {
        val old = AskJson.encodeToString(
            HomeJobAsItWasBeforeHeight.serializer(),
            HomeJobAsItWasBeforeHeight("torrent:abc:1", film, HomeJobState.DONE, audioOnly = false, bytes = 1_800),
        )

        val read = AskJson.decodeFromString(HomeJob.serializer(), old)

        assertNull(read.height)
        assertEquals(1_800, read.bytes)
    }

    @Test
    fun `a job from a new Pi is read by an old phone, which ignores the height`() {
        val sent = AskJson.encodeToString(
            HomeJob.serializer(),
            HomeJob("torrent:abc:1", film, HomeJobState.DONE, audioOnly = false, height = 720),
        )

        val read = AskJson.decodeFromString(HomeJobAsItWasBeforeHeight.serializer(), sent)

        assertEquals("torrent:abc:1", read.id)
        assertEquals(HomeJobState.DONE, read.state)
    }

    @Test
    fun `the height survives the round trip`() {
        val job = HomeJob("torrent:abc:1", film, HomeJobState.DONE, audioOnly = false, height = 720)

        val read = AskJson.decodeFromString(HomeJob.serializer(), AskJson.encodeToString(HomeJob.serializer(), job))

        assertEquals(720, read.height)
    }
}
