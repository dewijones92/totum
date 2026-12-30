package com.dewijones92.totum.ui.library

import com.dewijones92.totum.common.HttpUrl
import com.dewijones92.totum.data.backup.BackupItem
import com.dewijones92.totum.data.home.HomeJob
import com.dewijones92.totum.data.home.HomeJobState
import com.dewijones92.totum.domain.DownloadFacts
import com.dewijones92.totum.domain.DownloadFailureCause
import com.dewijones92.totum.domain.DownloadPhase
import com.dewijones92.totum.domain.DownloadState
import com.dewijones92.totum.domain.DownloadedMedia
import com.dewijones92.totum.domain.MediaItem
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.PlayHandle
import com.dewijones92.totum.domain.PlayableItem
import com.dewijones92.totum.domain.SourceId
import com.dewijones92.totum.domain.TransferPlace
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class TheDetailsFollowTheirDownloadTest {

    private val address = HttpUrl.of("https://www.youtube.com/watch?v=a")
    private val item =
        MediaItem(MediaItemId("a"), SourceId("s"), "Made up", publishedAt = null, duration = null, mediaUrl = address)
    private val facts = DownloadFacts(soundOnly = true, endedAtMs = 5)
    private val asked = mutableListOf<MediaItemId>()

    private fun every(
        inProgress: DownloadState.Downloading? = null,
        failed: LibraryViewModel.Failed? = null,
        finished: DownloadedMedia? = null,
        atHome: HomeJobState? = null,
    ): EveryDownload {
        val jobs = listOfNotNull(atHome?.let { HomeJob("a", madeUp, it, audioOnly = true) })
        val phone = listOfNotNull(inProgress?.let { LibraryViewModel.InProgress(item, it) })
        return EveryDownload(
            runningDownloads(phone, listOfNotNull(failed), jobs),
            listOfNotNull(failed),
            listOfNotNull(finished?.let { LibraryViewModel.Entry(it, sizeBytes = 1) }),
            HomeSection(available = true, jobs = jobs),
            onRetry = { asked += it },
        )
    }

    private val madeUp = BackupItem("a", "s", "Made up", contentKind = "STANDARD", playbackType = "VIDEO")

    private fun EveryDownload.phone() = detailsOf(item.id, onPi = false, facts)

    @Test
    fun `they are found while it waits, runs, fails and is here, and not once it is gone`() {
        val waits = DownloadState.Downloading(0, null, DownloadPhase.WaitingForSlot(1, 0))
        val here = DownloadedMedia(PlayableItem(item, PlayHandle.Video(address)), "/a", audioOnly = true)

        assertNotNull(every(inProgress = waits).phone()?.told?.transfer)
        assertEquals(5L, every(inProgress = DownloadState.Downloading(5, 9)).phone()?.told?.bytes)
        assertEquals("gone", every(failed = LibraryViewModel.Failed(item, "gone")).phone()?.told?.fault)
        assertNull(every(finished = here).phone()?.told?.transfer)
        assertNull(every().phone())
    }

    @Test
    fun `one that is on the phone and on the Pi is told from the place whose row was tapped`() {
        val both = every(inProgress = DownloadState.Downloading(5, 9), atHome = HomeJobState.DONE)

        assertEquals(TransferPlace.PHONE, both.phone()?.told?.place)
        assertEquals(TransferPlace.PI, both.phone()?.told?.transfer?.from)
        assertEquals(TransferPlace.PI, both.detailsOf(item.id, onPi = true, facts)?.told?.place)
    }

    @Test
    fun `only one that stopped at a film offers the film`() {
        val atAFilm = LibraryViewModel.Failed(item, "too big", cause = DownloadFailureCause.TOO_BIG_FOR_SOUND)

        assertNull(every(failed = LibraryViewModel.Failed(item, "gone")).phone()?.onFetchAnyway)
        every(failed = atAFilm).phone()?.onFetchAnyway?.invoke()

        assertEquals(listOf(item.id), asked)
    }
}
