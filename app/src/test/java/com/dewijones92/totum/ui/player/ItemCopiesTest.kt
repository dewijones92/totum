package com.dewijones92.totum.ui.player

import com.dewijones92.totum.common.HttpUrl
import com.dewijones92.totum.data.backup.toBackup
import com.dewijones92.totum.data.home.HomeJob
import com.dewijones92.totum.data.home.HomeJobState
import com.dewijones92.totum.data.home.PiKnowledge
import com.dewijones92.totum.domain.BYTES_PER_MB
import com.dewijones92.totum.domain.DownloadState
import com.dewijones92.totum.domain.KeptCopy
import com.dewijones92.totum.domain.KeptWhere
import com.dewijones92.totum.domain.MediaItem
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.PlayHandle
import com.dewijones92.totum.domain.PlayableItem
import com.dewijones92.totum.domain.SourceId
import com.dewijones92.totum.domain.keptWhere
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ItemCopiesTest {

    private val film = PlayableItem(
        MediaItem(
            MediaItemId("v1"),
            SourceId("torrent"),
            "A film",
            publishedAt = null,
            duration = null,
            mediaUrl = HttpUrl.of("https://totum.home/ts/stream/film.mkv"),
        ),
        PlayHandle.Podcast(),
    ).toBackup()

    private fun job(
        state: HomeJobState = HomeJobState.DONE,
        audioOnly: Boolean = false,
        bytes: Long = 0,
        height: Int? = null,
    ) = HomeJob("v1", film, state, audioOnly, bytes = bytes, height = height)

    private fun copies(phone: DownloadState, phoneBytes: Long?, home: HomeJob?): List<KeptCopy> {
        val pi = PiKnowledge.Heard(listOfNotNull(home).associateBy { MediaItemId(it.id) }, fromDisk = false)
        val id = MediaItemId("v1")
        return (keptWhere(id, phone, phoneBytes, pi.about(id)) as? KeptWhere.Here)?.copies.orEmpty()
    }

    @Test
    fun `a phone video copy says video, its height and its size`() {
        val kept = copies(DownloadState.Downloaded("/x", height = 720), 412 * MB, home = null)

        assertEquals(listOf("📱 Video · 720p · 412 MB"), kept.map { it.rowText() })
    }

    @Test
    fun `a Pi video copy says where it is and what it is`() {
        val kept = copies(DownloadState.NotDownloaded, null, job(bytes = 1_932_735_283, height = 1080))

        assertEquals(listOf("🏠 On the Pi · Video · 1080p · 1.93 GB"), kept.map { it.rowText() })
    }

    @Test
    fun `a sound copy never claims a height even when one was recorded`() {
        val kept = copies(DownloadState.Downloaded("/x", audioOnly = true, height = 720), 5 * MB, null)

        assertEquals(listOf("📱 Sound · 5 MB"), kept.map { it.rowText() })
    }

    @Test
    fun `a copy whose size is not known leaves the size out without a placeholder`() {
        val phone = copies(DownloadState.Downloaded("/x", audioOnly = true), null, null)
        val pi = copies(DownloadState.NotDownloaded, null, job(audioOnly = true, bytes = 0))

        assertEquals(listOf("📱 Sound"), phone.map { it.rowText() })
        assertEquals(listOf("🏠 On the Pi · Sound"), pi.map { it.rowText() })
    }

    @Test
    fun `each copy carries its own size`() {
        val kept = copies(
            DownloadState.Downloaded("/x", audioOnly = true),
            9 * MB,
            job(audioOnly = true, bytes = 40 * MB),
        )

        assertEquals(listOf("📱 Sound · 9 MB", "🏠 On the Pi · Sound · 40 MB"), kept.map { it.rowText() })
    }

    @Test
    fun `an item with no copy anywhere has no copy lines`() {
        assertEquals(emptyList<KeptCopy>(), copies(DownloadState.NotDownloaded, null, null))
        assertEquals(emptyList<KeptCopy>(), copies(DownloadState.Downloading(1, 2), null, null))
    }

    @Test
    fun `an older copy with no recorded height says nothing about quality`() {
        val kept = copies(DownloadState.Downloaded("/x"), null, null)

        assertEquals(listOf("📱 Video"), kept.map { it.rowText() })
    }

    @Test
    fun `both copies show when the phone and the Pi each hold one`() {
        val kept = copies(
            DownloadState.Downloaded("/x", height = 720),
            412 * MB,
            job(audioOnly = true, bytes = 40 * MB),
        )

        assertEquals(listOf("📱 Video · 720p · 412 MB", "🏠 On the Pi · Sound · 40 MB"), kept.map { it.rowText() })
        assertEquals(listOf("📱 On the phone", "🏠 On the Pi"), kept.map { it.place.label() })
    }

    @Test
    fun `a Pi job that is not finished is not a copy yet`() {
        assertEquals(
            emptyList<KeptCopy>(),
            copies(DownloadState.NotDownloaded, null, job(state = HomeJobState.DOWNLOADING)),
        )
    }

    @Test
    fun `an unfinished Pi transfer stays visible when the phone already has its own copy`() {
        val phoneCopy = DownloadState.Downloaded("/x")

        assertTrue(homeTransferShown(job(state = HomeJobState.DOWNLOADING), phoneCopy))
        assertTrue(homeTransferShown(job(state = HomeJobState.FAILED), phoneCopy))
    }

    @Test
    fun `a finished Pi job is a copy line not a transfer`() {
        assertFalse(homeTransferShown(job(state = HomeJobState.DONE), DownloadState.Downloaded("/x")))
    }

    @Test
    fun `no Pi job means no Pi line`() {
        assertFalse(homeTransferShown(null, DownloadState.NotDownloaded))
    }

    @Test
    fun `the phone downloading hides the Pi transfer line so only one progress shows`() {
        assertFalse(homeTransferShown(job(state = HomeJobState.DOWNLOADING), DownloadState.Downloading(1, 2)))
    }

    private companion object {
        const val MB = BYTES_PER_MB
    }
}
