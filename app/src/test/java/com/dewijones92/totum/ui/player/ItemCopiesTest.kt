package com.dewijones92.totum.ui.player

import com.dewijones92.totum.common.HttpUrl
import com.dewijones92.totum.data.backup.toBackup
import com.dewijones92.totum.data.home.HomeJob
import com.dewijones92.totum.data.home.HomeJobState
import com.dewijones92.totum.data.home.PiKnowledge
import com.dewijones92.totum.domain.BYTES_PER_MB
import com.dewijones92.totum.domain.CopyForm
import com.dewijones92.totum.domain.CopyPlace
import com.dewijones92.totum.domain.DownloadState
import com.dewijones92.totum.domain.KeptCopy
import com.dewijones92.totum.domain.KeptWhere
import com.dewijones92.totum.domain.MediaItem
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.PlayHandle
import com.dewijones92.totum.domain.PlayableItem
import com.dewijones92.totum.domain.SourceId
import com.dewijones92.totum.domain.keptWhere
import com.dewijones92.totum.ui.common.copyLines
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

    private fun lines(phone: DownloadState, phoneBytes: Long?, home: HomeJob?, nothingHere: Boolean = true) =
        KeptWhere.Here(copies(phone, phoneBytes, home)).copyLines(nothingHere).map { "${it.says} ${it.facts}".trim() }

    @Test
    fun `a copy here says so first, then what it is, its height and its size`() {
        val said = lines(DownloadState.Downloaded("/x", height = 720), 412 * MB, home = null)

        assertEquals(listOf("HERE Video · 720p · 412\u00A0MB"), said)
    }

    @Test
    fun `a copy on the Pi alone says only there, and what it is`() {
        val said = lines(DownloadState.NotDownloaded, null, job(bytes = 1_957_617_746, height = 1040))

        assertEquals(listOf("ONLY_ON_PI Video · 1080p · 1.96\u00A0GB"), said)
    }

    @Test
    fun `only is not said while a copy is on its way here or before the downloads were read`() {
        val said = lines(DownloadState.Downloading(1, 2), null, job(), nothingHere = false)

        assertEquals(listOf("ON_PI Video"), said)
    }

    @Test
    fun `the same copy on the Pi too is said second, in no more words than that`() {
        val said = lines(DownloadState.Downloaded("/x", height = 1080), 40 * MB, job(bytes = 40 * MB, height = 1080))

        assertEquals(listOf("HERE Video · 1080p · 40\u00A0MB", "ALSO_ON_PI"), said)
    }

    @Test
    fun `another form on the Pi is named, because that is why there are two`() {
        val said = lines(
            DownloadState.Downloaded("/x", height = 720),
            412 * MB,
            job(audioOnly = true, bytes = 40 * MB),
        )

        assertEquals(listOf("HERE Video · 720p · 412\u00A0MB", "ALSO_ON_PI Sound · 40\u00A0MB"), said)
    }

    @Test
    fun `another height or size on the Pi is named, and one that nobody knows here is not called different`() {
        val smaller = DownloadState.Downloaded("/x", height = 720)

        assertEquals(
            listOf("HERE Video · 720p · 412\u00A0MB", "ALSO_ON_PI 1080p · 900\u00A0MB"),
            lines(smaller, 412 * MB, job(bytes = 900 * MB, height = 1080)),
        )
        assertEquals(
            listOf("HERE Video · 720p · 412\u00A0MB", "ALSO_ON_PI 900\u00A0MB"),
            lines(smaller, 412 * MB, job(bytes = 900 * MB, height = 720)),
        )
        assertEquals(
            listOf("HERE Video", "ALSO_ON_PI"),
            lines(DownloadState.Downloaded("/x"), null, job(bytes = 900 * MB, height = 1080)),
        )
    }

    @Test
    fun `two heights with one name are not a difference`() {
        val said = lines(DownloadState.Downloaded("/x", height = 1040), null, job(height = 1080))

        assertEquals(listOf("HERE Video · 1080p", "ALSO_ON_PI"), said)
    }

    @Test
    fun `sound and video here play offline, a photo only is here`() {
        fun offline(form: CopyForm) = KeptWhere.Here(CopyPlace.entries.map { KeptCopy(it, form) })
            .copyLines(nothingHere = false).map { it.playsOffline }

        assertEquals(listOf(true, false), offline(CopyForm.SOUND))
        assertEquals(listOf(true, false), offline(CopyForm.VIDEO))
        assertEquals(listOf(false, false), offline(CopyForm.PICTURE))
    }

    @Test
    fun `a sound copy never claims a height even when one was recorded`() {
        val said = lines(DownloadState.Downloaded("/x", audioOnly = true, height = 720), 5 * MB, null)

        assertEquals(listOf("HERE Sound · 5\u00A0MB"), said)
    }

    @Test
    fun `a copy whose size is not known leaves the size out without a placeholder`() {
        assertEquals(listOf("HERE Sound"), lines(DownloadState.Downloaded("/x", audioOnly = true), null, null))
        assertEquals(
            listOf("ONLY_ON_PI Sound"),
            lines(DownloadState.NotDownloaded, null, job(audioOnly = true, bytes = 0)),
        )
    }

    @Test
    fun `an item with no copy anywhere has no copy lines`() {
        assertEquals(emptyList<KeptCopy>(), copies(DownloadState.NotDownloaded, null, null))
        assertEquals(emptyList<KeptCopy>(), copies(DownloadState.Downloading(1, 2), null, null))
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
