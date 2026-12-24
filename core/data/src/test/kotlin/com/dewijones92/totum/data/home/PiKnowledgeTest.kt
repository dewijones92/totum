package com.dewijones92.totum.data.home

import com.dewijones92.totum.data.backup.BackupItem
import com.dewijones92.totum.domain.CopyForm
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.PiSays
import org.junit.Assert.assertEquals
import org.junit.Test

class PiKnowledgeTest {

    private val id = MediaItemId("v1")

    private fun job(state: HomeJobState, retry: HomeRetry? = null, bytes: Long = 0) = HomeJob(
        id = id.value,
        item = BackupItem(id.value, "s", "A video", contentKind = "STANDARD", playbackType = "podcast"),
        state = state,
        audioOnly = false,
        bytes = bytes,
        retry = retry,
        height = 720,
    )

    private fun said(job: HomeJob, fromDisk: Boolean = false) =
        PiKnowledge.Heard(mapOf(id to job), fromDisk).about(id)

    @Test
    fun `no Pi, a silent Pi and a Pi without the item are three different answers`() {
        assertEquals(PiSays.NoPi, PiKnowledge.NoPi.about(id))
        assertEquals(PiSays.Asking, PiKnowledge.Asking.about(id))
        assertEquals(PiSays.NotHeard, PiKnowledge.NotHeard.about(id))
        assertEquals(PiSays.HasNothing, PiKnowledge.Heard(emptyMap(), fromDisk = false).about(id))
        assertEquals(PiSays.HasNothing, PiKnowledge.Heard(emptyMap(), fromDisk = true).about(id))
    }

    @Test
    fun `a finished job is a copy, from a live list or a remembered one`() {
        val done = PiSays.HasIt(CopyForm.VIDEO, 720, 9)
        assertEquals(done, said(job(HomeJobState.DONE, bytes = 9)))
        assertEquals(done, said(job(HomeJobState.DONE, bytes = 9), fromDisk = true))
        assertEquals(PiSays.HasIt(CopyForm.VIDEO, 720, null), said(job(HomeJobState.DONE)))
    }

    @Test
    fun `a running or retrying job is on its way, but a remembered one may have ended since`() {
        val retrying = job(HomeJobState.FAILED, HomeRetry(2, 4, 1))
        assertEquals(PiSays.OnItsWay, said(job(HomeJobState.DOWNLOADING)))
        assertEquals(PiSays.OnItsWay, said(retrying))
        assertEquals(PiSays.NotHeard, said(job(HomeJobState.DOWNLOADING), fromDisk = true))
        assertEquals(PiSays.NotHeard, said(retrying, fromDisk = true))
    }

    @Test
    fun `a remembered running job claims nothing while the Pi is being asked`() {
        val asking = PiKnowledge.Heard(
            mapOf(id to job(HomeJobState.DOWNLOADING), MediaItemId("v2") to job(HomeJobState.DONE)),
            fromDisk = true,
            stillAsking = true,
        )
        assertEquals(PiSays.Asking, asking.about(id))
        assertEquals("a finished one is remembered", PiSays.HasIt(CopyForm.VIDEO, 720), asking.about(MediaItemId("v2")))
    }

    @Test
    fun `a job that failed for good left nothing behind`() {
        assertEquals(PiSays.HasNothing, said(job(HomeJobState.FAILED)))
        assertEquals(PiSays.HasNothing, said(job(HomeJobState.FAILED), fromDisk = true))
    }

    @Test
    fun `only finished jobs count as files on the Pi`() {
        val heard = PiKnowledge.Heard(
            mapOf(id to job(HomeJobState.DONE), MediaItemId("v2") to job(HomeJobState.WAITING)),
            fromDisk = false,
        )
        assertEquals(listOf(id.value), heard.finished.map { it.id })
        assertEquals(emptyList<HomeJob>(), PiKnowledge.NotHeard.finished)
    }
}
