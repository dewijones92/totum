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

/**
 * The Pi says when a job was queued and when it finished, on the same `HomeJob` the phone already reads
 * (report 20261203T070300-21ee3421: sorting the Pi's downloads by newest could not put a film near the top).
 * An old phone must read a new Pi and a new phone an old Pi, so both fields are optional on the wire.
 */
class HomeJobTimesTest {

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
    private data class HomeJobAsItWasBeforeTimes(
        val id: String,
        val item: BackupItem,
        val state: HomeJobState,
        val audioOnly: Boolean,
        val bytes: Long = 0,
        val totalBytes: Long? = null,
        val error: String? = null,
        val retry: HomeRetry? = null,
    )

    @Test
    fun `a job from an old Pi, with no times, reads as having none`() {
        val old = AskJson.encodeToString(
            HomeJobAsItWasBeforeTimes.serializer(),
            HomeJobAsItWasBeforeTimes("torrent:abc:1", film, HomeJobState.DONE, audioOnly = false),
        )

        val read = AskJson.decodeFromString(HomeJob.serializer(), old)

        assertNull(read.queuedAtEpochMs)
        assertNull(read.finishedAtEpochMs)
        assertNull("no time known, so no added time", read.addedAtEpochMs)
    }

    @Test
    fun `a job from a new Pi is read by an old phone, which ignores the times`() {
        val sent = AskJson.encodeToString(
            HomeJob.serializer(),
            HomeJob(
                "torrent:abc:1",
                film,
                HomeJobState.DONE,
                audioOnly = false,
                queuedAtEpochMs = 1_000,
                finishedAtEpochMs = 2_000,
            ),
        )

        val read = AskJson.decodeFromString(HomeJobAsItWasBeforeTimes.serializer(), sent)

        assertEquals("torrent:abc:1", read.id)
        assertEquals(HomeJobState.DONE, read.state)
    }

    @Test
    fun `the times survive the round trip`() {
        val job = HomeJob(
            "torrent:abc:1",
            film,
            HomeJobState.DONE,
            audioOnly = false,
            queuedAtEpochMs = 1_000,
            finishedAtEpochMs = 2_000,
        )

        val read = AskJson.decodeFromString(HomeJob.serializer(), AskJson.encodeToString(HomeJob.serializer(), job))

        assertEquals(job, read)
    }

    @Test
    fun `when it was added is when it finished, and when it was queued until then`() {
        val queued = HomeJob("a", film, HomeJobState.DOWNLOADING, false, queuedAtEpochMs = 1_000)
        val finished = queued.copy(state = HomeJobState.DONE, finishedAtEpochMs = 2_000)

        assertEquals(1_000L, queued.addedAtEpochMs)
        assertEquals(2_000L, finished.addedAtEpochMs)
    }
}
