package com.dewijones92.totum.ui.search

import com.dewijones92.totum.data.backup.BackupItem
import com.dewijones92.totum.data.home.HomeJob
import com.dewijones92.totum.data.home.HomeJobState
import com.dewijones92.totum.data.home.HomeRetry
import com.dewijones92.totum.data.home.PiKnowledge
import com.dewijones92.totum.domain.CopyForm
import com.dewijones92.totum.domain.CopyPlace
import com.dewijones92.totum.domain.DownloadState
import com.dewijones92.totum.domain.KeptCopy
import com.dewijones92.totum.domain.KeptWhere
import com.dewijones92.totum.domain.MediaItemId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TorrentAtHomeTest {
    private val film =
        BackupItem("torrent:2db6:1", "torrent", "Tin Stork 5", contentKind = "STANDARD", playbackType = "VIDEO")
    private fun job(id: String, state: HomeJobState, bytes: Long = 0) =
        HomeJob(id, film.copy(itemId = id), state, false, bytes, 1_000)
    private val nothingOnPhone: (MediaItemId) -> DownloadState = { DownloadState.NotDownloaded }

    @Test
    fun `a film deleted from the phone but at home offers the copy back`() {
        val jobs = listOf(job("torrent:2db6:1", HomeJobState.DONE)).associateBy { MediaItemId(it.id) }
        assertEquals(
            TorrentAtHome.Ready(listOf(MediaItemId("torrent:2db6:1"))),
            torrentAtHome("2DB6", jobs, nothingOnPhone)
        )
    }

    @Test
    fun `on the phone too it only says so, and while downloading it gives the percentage`() {
        val done = listOf(job("torrent:2db6:1", HomeJobState.DONE)).associateBy { MediaItemId(it.id) }
        assertEquals(TorrentAtHome.AlsoOnPhone, torrentAtHome("2db6", done) { DownloadState.Downloaded("/x.mkv") })
        val running = listOf(
            job("torrent:2db6:1", HomeJobState.DOWNLOADING, bytes = 450)
        ).associateBy { MediaItemId(it.id) }
        assertEquals(
            TorrentAtHome.Downloading(45, listOf(MediaItemId("torrent:2db6:1"))),
            torrentAtHome("2db6", running, nothingOnPhone),
        )
    }

    @Test
    fun `extras done at home do not make the film ready, the film does`() {
        val extra = MediaItemId("torrent:2db6:2")
        val extras = setOf(extra)
        val filmRunning = listOf(
            job("torrent:2db6:1", HomeJobState.DOWNLOADING, bytes = 80),
            job("torrent:2db6:2", HomeJobState.DONE),
        ).associateBy { MediaItemId(it.id) }
        assertEquals(
            TorrentAtHome.Downloading(8, listOf(MediaItemId("torrent:2db6:1"))),
            torrentAtHome("2db6", filmRunning, extras, nothingOnPhone),
        )

        val filmDone = listOf(
            job("torrent:2db6:1", HomeJobState.DONE),
            job("torrent:2db6:2", HomeJobState.DONE),
        ).associateBy { MediaItemId(it.id) }
        assertEquals(
            TorrentAtHome.Ready(listOf(MediaItemId("torrent:2db6:1"))),
            torrentAtHome("2db6", filmDone, extras, nothingOnPhone),
        )
    }

    @Test
    fun `a film the Pi is retrying is still downloading, not gone`() {
        val retrying = listOf(
            job("torrent:2db6:1", HomeJobState.WAITING).copy(retry = HomeRetry(2, 4, 1)),
        ).associateBy { MediaItemId(it.id) }
        assertEquals(
            TorrentAtHome.Downloading(0, listOf(MediaItemId("torrent:2db6:1"))),
            torrentAtHome("2db6", retrying, nothingOnPhone),
        )
    }

    @Test
    fun `a running torrent names every file still running so cancel can stop them all`() {
        val jobs = listOf(
            job("torrent:2db6:1", HomeJobState.DOWNLOADING, bytes = 80),
            job("torrent:2db6:2", HomeJobState.WAITING),
            job("torrent:ffff:1", HomeJobState.DOWNLOADING),
        ).associateBy { MediaItemId(it.id) }

        val state = torrentAtHome("2db6", jobs, nothingOnPhone) as TorrentAtHome.Downloading

        assertEquals(listOf(MediaItemId("torrent:2db6:1"), MediaItemId("torrent:2db6:2")), state.running)
    }

    @Test
    fun `another torrent or no hash says nothing`() {
        val jobs = listOf(job("torrent:ffff:1", HomeJobState.DONE)).associateBy { MediaItemId(it.id) }
        assertNull(torrentAtHome("2db6", jobs, nothingOnPhone))
        assertNull(torrentAtHome(null, jobs, nothingOnPhone))
    }

    private fun heard(vararg jobs: HomeJob) =
        PiKnowledge.Heard(jobs.associateBy { MediaItemId(it.id) }, fromDisk = false)

    private fun kept(
        knowledge: PiKnowledge,
        phone: Map<MediaItemId, DownloadState> = emptyMap(),
        extras: Set<MediaItemId> = emptySet(),
    ) = torrentKept("2DB6", knowledge, extras, phone)

    @Test
    fun `a result says where its one file is kept, on the Pi and on the phone`() {
        val one = MediaItemId("torrent:2db6:1")
        val onPi = KeptCopy(CopyPlace.PI, CopyForm.VIDEO, bytes = 700)

        assertEquals(KeptWhere.Here(listOf(onPi)), kept(heard(job(one.value, HomeJobState.DONE, bytes = 700))))
        assertEquals(
            KeptWhere.Here(listOf(KeptCopy(CopyPlace.PHONE, CopyForm.VIDEO), onPi)),
            kept(
                heard(job(one.value, HomeJobState.DONE, bytes = 700)),
                phone = mapOf(one to DownloadState.Downloaded("/x.mkv")),
            ),
        )
    }

    @Test
    fun `only on the Pi is not claimed for a torrent while one of its files is on its way here`() {
        val on = mapOf<MediaItemId, DownloadState>(MediaItemId("torrent:2db6:2") to DownloadState.Downloading(1, 2))

        assertFalse(noneComingHere("2DB6", on))
        assertTrue("another torrent's file says nothing about this one", noneComingHere("ffff", on))
        assertTrue(noneComingHere("2db6", mapOf(MediaItemId("torrent:2db6:1") to DownloadState.NotDownloaded)))
    }

    @Test
    fun `several files are one line with their size together, and an extra is not one of them`() {
        val jobs = heard(
            job("torrent:2db6:1", HomeJobState.DONE, bytes = 700),
            job("torrent:2db6:2", HomeJobState.DONE, bytes = 300),
            job("torrent:2db6:3", HomeJobState.DONE, bytes = 5),
        )

        assertEquals(
            KeptWhere.Here(listOf(KeptCopy(CopyPlace.PI, CopyForm.FILES, bytes = 1_000))),
            kept(jobs, extras = setOf(MediaItemId("torrent:2db6:3"))),
        )
    }

    @Test
    fun `a result nobody has says so, one on its way says so, and a silent Pi is not a no`() {
        assertEquals(KeptWhere.NotSaved, kept(heard()))
        assertEquals(KeptWhere.OnItsWay, kept(heard(job("torrent:2db6:1", HomeJobState.DOWNLOADING))))
        assertEquals(KeptWhere.NotKnown, kept(PiKnowledge.NotHeard))
        assertEquals(KeptWhere.Asking, kept(PiKnowledge.Asking))
        assertNull("which torrent it is was not said", torrentKept(null, heard(), emptySet(), emptyMap()))
    }
}
