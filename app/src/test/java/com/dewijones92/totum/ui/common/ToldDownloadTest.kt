package com.dewijones92.totum.ui.common

import com.dewijones92.totum.common.Carries
import com.dewijones92.totum.common.FetchedFormat
import com.dewijones92.totum.common.HttpUrl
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
import com.dewijones92.totum.domain.MediaItem
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.MediaKind
import com.dewijones92.totum.domain.SourceId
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

    private fun DownloadState.kind(facts: DownloadFacts?, pillar: MediaKind? = MediaKind.VIDEO) =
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

    private val item = BackupItem("a", "s", "Made up", contentKind = "STANDARD", playbackType = "VIDEO")

    @Test
    fun `a download on the Pi is told the same way, and an older Pi tells what it can`() {
        val facts = DownloadFacts(AskedBy.A_PERSON, soundOnly = true, came = came(sound))
        val job = HomeJob("a", item, HomeJobState.DOWNLOADING, audioOnly = false, facts = facts.kept())

        assertEquals(FetchedKind.SOUND, job.told(MediaKind.VIDEO).kind)
        assertEquals(FactLine.Kept(TransferPlace.PI, 7), job.told(MediaKind.VIDEO).lines(7).last())
        assertNull("it does not say what was asked for", job.copy(facts = null).told(MediaKind.VIDEO).kind)
    }

    @Test
    fun `while a new copy is on its way, the one that is there is told, on the phone and on the Pi`() {
        val held = DownloadFacts(soundOnly = true, endedAtMs = 5, came = came(sound))
        val facts = DownloadFacts(soundOnly = false, came = came(film), copyHeld = held)
        val job = HomeJob("a", item, HomeJobState.DONE, audioOnly = true, facts = facts.kept())

        assertEquals(FetchedKind.SOUND, DownloadState.Downloaded("/a").kind(facts))
        assertEquals(FetchedKind.SOUND, job.told(MediaKind.VIDEO).kind)
        assertNull("nobody knows", job.copy(facts = facts.copy(copyHeld = null).kept()).told(MediaKind.VIDEO).kind)
    }

    @Test
    fun `what the home server keeps is no episode, and a video without a media address is a video`() {
        fun item(id: String, source: String, url: String?) = MediaItem(
            MediaItemId(id),
            SourceId(source),
            "Made up",
            publishedAt = null,
            duration = null,
            mediaUrl = url?.let(HttpUrl::of),
        )
        fun kind(item: MediaItem, facts: DownloadFacts? = DownloadFacts(soundOnly = false)) =
            running.kind(facts, item.toldPillar)

        val torrent = item("torrent:aaa:1", "torrents", "https://home.test/aaa/1")
        val jellyfin = item("jellyfin:aaa", "jellyfin:films", "https://home.test/aaa")

        assertNull(torrent.toldPillar)
        assertNull(jellyfin.toldPillar)
        assertEquals(FetchedKind.FILM_ASKED, kind(torrent))
        assertEquals(FetchedKind.SOUND_ASKED, kind(torrent, DownloadFacts(soundOnly = true)))
        assertNull(kind(torrent, null))
        assertEquals(FetchedKind.FILM_ASKED, kind(jellyfin))
        assertEquals(FetchedKind.FILM_ASKED, kind(item("a", "yt", null)))
        assertEquals(FetchedKind.EPISODE, kind(item("b", "feed", "https://feed.test/b.mp3")))
    }

    @Test
    fun `an in-progress Pi download with null pillar still tells kind, requested height, size and source`() {
        val torrentItem = MediaItem(
            id = MediaItemId("torrent:aaa:1"),
            sourceId = SourceId("torrents"),
            title = "Example Film",
            publishedAt = null,
            duration = null,
            author = "Example Studio",
            mediaUrl = HttpUrl.of("https://home.test/aaa/1"),
        )
        val facts = DownloadFacts(
            askedBy = AskedBy.A_PERSON,
            beganAtMs = 1_000L,
            endedAtMs = null,
            soundOnly = false,
            mostHeight = 1080,
            came = null,
        )
        val job = HomeJob(
            id = torrentItem.id.value,
            item = BackupItem(
                torrentItem.id.value,
                torrentItem.sourceId.value,
                torrentItem.title,
                author = torrentItem.author,
                contentKind = "STANDARD",
                playbackType = "PODCAST",
            ),
            state = HomeJobState.DOWNLOADING,
            audioOnly = false,
            bytes = 120_000_000L,
            totalBytes = 500_000_000L,
            facts = facts.kept(),
        )

        val told = job.told(torrentItem.toldPillar)

        assertNull(told.pillar)
        assertEquals(TransferPlace.PI, told.place)
        assertEquals(FetchedKind.FILM_ASKED, told.kind)
        assertEquals(1080, told.askedHeight)
        assertEquals(120_000_000L, told.bytes)
        assertEquals(500_000_000L, told.wholeBytes)
        assertTrue(FactLine.NotKnownYet in told.lines())
        assertEquals(
            DownloadSource(DownloadSourceKind.TORRENT, "Example Studio"),
            downloadSourceOf(torrentItem, told.pillar),
        )
    }

    @Test
    fun `downloadSourceOf classifies YouTube, podcast, torrent and Jellyfin items`() {
        fun media(id: String, source: String, url: String?, author: String? = null) = MediaItem(
            MediaItemId(id),
            SourceId(source),
            "Example",
            publishedAt = null,
            duration = null,
            author = author,
            mediaUrl = url?.let(HttpUrl::of),
        )

        val video = media("abc123DEF_0", "yt", "https://www.youtube.com/watch?v=abc123DEF_0", "Example Channel")
        val podcast = media("ep1", "feed", "https://feed.test/ep1.mp3", "Example Show")
        val jellyfin = media("jellyfin:item1", "jellyfin:films", "https://home.test/item1", "Library")

        assertEquals(
            DownloadSource(DownloadSourceKind.YOUTUBE, "Example Channel"),
            downloadSourceOf(video, video.toldPillar),
        )
        assertEquals(
            DownloadSource(DownloadSourceKind.PODCAST, "Example Show"),
            downloadSourceOf(podcast, podcast.toldPillar),
        )
        assertEquals(
            DownloadSource(DownloadSourceKind.JELLYFIN, "Library"),
            downloadSourceOf(jellyfin, jellyfin.toldPillar),
        )
    }

    @Test
    fun `a file of which only its number is known is told too`() {
        val told = running.told(MediaKind.VIDEO, DownloadFacts(came = came(FetchedFormat(Carries.SOUND, "251"))))!!

        assertEquals(FactLine.File(emptyList(), null, null, "251"), told.fileLine())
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
        assertNull("no time while the speed is not known", ready.toSay(2_000, null))
        assertEquals("and then the same as before", 100_000L, ready.toSay(2_000, 97))
        assertEquals(400_000L, ready.toSay(3_000, 397))
    }
}
