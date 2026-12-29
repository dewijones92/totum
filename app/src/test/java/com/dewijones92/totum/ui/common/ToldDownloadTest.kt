package com.dewijones92.totum.ui.common

import com.dewijones92.totum.common.Carries
import com.dewijones92.totum.common.FetchedFormat
import com.dewijones92.totum.common.OfferedFormats
import com.dewijones92.totum.data.backup.BackupItem
import com.dewijones92.totum.data.download.kept
import com.dewijones92.totum.data.home.HomeJob
import com.dewijones92.totum.data.home.HomeJobState
import com.dewijones92.totum.domain.AskedBy
import com.dewijones92.totum.domain.DownloadFacts
import com.dewijones92.totum.domain.DownloadPhase
import com.dewijones92.totum.domain.DownloadRoute
import com.dewijones92.totum.domain.DownloadState
import com.dewijones92.totum.domain.MediaKind
import com.dewijones92.totum.domain.TransferPlace
import com.dewijones92.totum.domain.TriesSoFar
import com.dewijones92.totum.domain.WhatCame
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ToldDownloadTest {

    private val sound = FetchedFormat(Carries.SOUND, "251", "webm", "opus", kbps = 128, language = "en")
    private val film = FetchedFormat(Carries.FILM, "91", "mp4", "mp4a.40.2", "avc1.4d400c", height = 144)
    private val running = DownloadState.Downloading(18, 41)

    private fun DownloadState.kind(facts: DownloadFacts?, pillar: MediaKind = MediaKind.VIDEO) =
        told(pillar, facts)?.kind

    private fun came(format: FetchedFormat) = WhatCame(DownloadRoute.YT_DLP, format)

    @Test
    fun `what comes is told as what it is, and before that only as what was asked for`() {
        val asked = DownloadFacts(soundOnly = true)

        assertEquals(FetchedKind.SOUND_ASKED, running.kind(asked))
        assertEquals(FetchedKind.FILM_ASKED, running.kind(DownloadFacts(soundOnly = false)))
        assertEquals(FetchedKind.SOUND, running.kind(asked.copy(came = came(sound))))
        assertEquals(FetchedKind.FILM_FOR_ITS_SOUND, running.kind(asked.copy(came = came(film))))
        assertEquals(FetchedKind.FILM, running.kind(DownloadFacts(soundOnly = false, came = came(film))))
        assertNull("nobody told", running.kind(null))
        assertEquals("an episode is its own file", FetchedKind.EPISODE, running.kind(null, MediaKind.PODCAST))
    }

    @Test
    fun `the height asked for is told until the film itself is known`() {
        val asked = DownloadFacts(soundOnly = false, mostHeight = 1080)

        assertEquals(1080, running.told(MediaKind.VIDEO, asked)?.askedHeight)
        val known = running.told(MediaKind.VIDEO, asked.copy(came = came(film)))!!
        assertNull(known.askedHeight)
        assertEquals(144, known.height)
    }

    @Test
    fun `the file a state names is told before the facts have it`() {
        assertEquals(FetchedKind.SOUND, running.copy(came = came(sound)).kind(DownloadFacts(soundOnly = true)))
    }

    @Test
    fun `an old copy with nothing known says nothing of it`() {
        val old = DownloadState.Downloaded("/a").told(MediaKind.VIDEO, null)!!

        assertNull(old.kind)
        assertEquals(listOf(FactLine.Kept(TransferPlace.PHONE, null)), old.lines())
    }

    @Test
    fun `every line that is known is told, in one order`() {
        val offered = OfferedFormats(0, 3, 0)
        val facts = DownloadFacts(
            AskedBy.THE_APP,
            beganAtMs = 5,
            soundOnly = true,
            came = WhatCame(DownloadRoute.SIGNED_IN, sound, offered, listOf("no sound by itself")),
            tries = TriesSoFar(2, 5, "the connection broke"),
            wifiOnly = true,
        )

        val lines = running.copy(phase = DownloadPhase.WaitingForWifi(0, 0)).told(MediaKind.VIDEO, facts)!!.lines(12)

        assertTrue(lines.first().toString(), lines.first() is FactLine.Waits)
        assertEquals(
            listOf(
                FactLine.File(listOf("Opus"), 128, "webm", "251"),
                FactLine.Language("en"),
                FactLine.Route(DownloadRoute.SIGNED_IN),
                FactLine.PassedOver("no sound by itself"),
                FactLine.Offered(offered),
                FactLine.Asked(AskedBy.THE_APP),
                FactLine.Began(5),
                FactLine.Again(TriesSoFar(2, 5, "the connection broke")),
                FactLine.Network(wifiOnly = true),
                FactLine.Kept(TransferPlace.PHONE, 12),
            ),
            lines.drop(1),
        )
    }

    @Test
    fun `while the file is not known it says so, and only of a video`() {
        val video = running.told(MediaKind.VIDEO, null)!!.lines()

        assertTrue(FactLine.NotKnownYet in video)
        assertFalse(FactLine.NotKnownYet in running.told(MediaKind.PODCAST, null)!!.lines())
    }

    @Test
    fun `a failed one begins with why, and says when it stopped`() {
        val failed = DownloadState.Failed("no space").told(MediaKind.VIDEO, DownloadFacts(endedAtMs = 9))!!

        assertEquals(FactLine.Fault("no space"), failed.lines().first())
        assertTrue(FactLine.Ended(9, failed = true) in failed.lines())
    }

    @Test
    fun `a download on the Pi is told the same way, and an older Pi tells what it can`() {
        val item = BackupItem("a", "s", "Made up", contentKind = "STANDARD", playbackType = "VIDEO")
        val facts = DownloadFacts(AskedBy.A_PERSON, soundOnly = true, came = came(sound))
        val job = HomeJob("a", item, HomeJobState.DOWNLOADING, audioOnly = true, facts = facts.kept())

        assertEquals(FetchedKind.SOUND, job.told(MediaKind.VIDEO).kind)
        assertEquals(FactLine.Kept(TransferPlace.PI, 7), job.told(MediaKind.VIDEO).lines(7).last())
        assertEquals(FetchedKind.SOUND_ASKED, job.copy(facts = null).told(MediaKind.VIDEO).kind)
    }

    @Test
    fun `codecs have the names people know`() {
        assertEquals(
            listOf("Opus", "AAC", "H.264", "AV1", "VP9", "newcodec.1"),
            listOf("opus", "mp4a.40.2", "avc1.64001F", "av01.0.08M", "vp09.00.41", "newcodec.1").map(::codecName),
        )
    }

    @Test
    fun `the time it is ready is said once, and again only when it moved by more than a minute`() {
        val ready = ReadyAt()

        assertNull(ready.toSay(0, null))
        assertEquals(100_000L, ready.toSay(0, 100))
        assertEquals("a second later it says the same", 100_000L, ready.toSay(1_000, 97))
        assertEquals("and while the speed is not known", 100_000L, ready.toSay(2_000, null))
        assertEquals(400_000L, ready.toSay(3_000, 397))
    }
}
