package com.dewijones92.totum.ui.player

import com.dewijones92.totum.common.Carries
import com.dewijones92.totum.common.FetchedFormat
import com.dewijones92.totum.common.HttpUrl
import com.dewijones92.totum.data.labels.voices.VoicesOutcome
import com.dewijones92.totum.domain.AlbumRef
import com.dewijones92.totum.domain.DownloadFacts
import com.dewijones92.totum.domain.DownloadPhase
import com.dewijones92.totum.domain.DownloadRoute
import com.dewijones92.totum.domain.DownloadState
import com.dewijones92.totum.domain.ItemLabels
import com.dewijones92.totum.domain.KeptWhere
import com.dewijones92.totum.domain.MediaContentKind
import com.dewijones92.totum.domain.MediaItem
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.MediaKind
import com.dewijones92.totum.domain.SkipSegment
import com.dewijones92.totum.domain.SourceId
import com.dewijones92.totum.domain.WhatCame
import com.dewijones92.totum.domain.transfer
import com.dewijones92.totum.playback.PlaybackState
import com.dewijones92.totum.targets.DeviceMark
import com.dewijones92.totum.targets.DeviceMarkState
import com.dewijones92.totum.targets.NotedPlace
import com.dewijones92.totum.targets.OtherPlace
import com.dewijones92.totum.ui.common.CopyLine
import com.dewijones92.totum.ui.common.CopySays
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.Instant
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds

class ItemFactsTest {

    private val published = Instant.parse("2024-03-12T10:00:00Z")

    private val state = PlaybackState(
        itemId = MediaItemId("v1"),
        title = "Pond Show S2E5",
        artist = "Channel 4",
        artworkUrl = null,
        isPlaying = true,
        positionMs = 0,
        durationMs = 1_421_000,
        speed = 1f,
        chapters = emptyList(),
    )

    private val listed = MediaItem(
        id = MediaItemId("v1"),
        sourceId = SourceId("yt"),
        title = "Pond Show S2E5",
        publishedAt = published,
        duration = 23.minutes,
        author = "Channel 9 Comedy",
        publisher = "Channel 4",
        viewsText = "1.2M views",
        sourceUrl = HttpUrl.of("https://www.youtube.com/watch?v=v1"),
    )

    @Test
    fun `everything the row knew reaches the player, in a fixed order, blanks left out`() {
        val facts = itemFacts(listed, state, DownloadState.Downloaded("/x/v1.media", audioOnly = true), 48_000_000)

        assertEquals(
            listOf(
                ItemFact.Published(published, null),
                ItemFact.Length(23.minutes.inWholeMilliseconds),
                ItemFact.Views("1.2M views"),
                ItemFact.By("Channel 9 Comedy"),
                ItemFact.Publisher("Channel 4"),
                ItemFact.Kind(MediaContentKind.STANDARD, isVideo = true),
                ItemFact.Copy(CopyLine(CopySays.HERE, "Sound · 48\u00A0MB", playsOffline = true)),
                ItemFact.Source("www.youtube.com"),
            ),
            facts,
        )
    }

    @Test
    fun `an item nobody can label says how asking the AI at home ended, and a song says nothing of it`() {
        fun whoTalksIn(item: MediaItem, asked: VoicesOutcome? = VoicesOutcome.TOO_SHORT, waiting: Boolean = false) =
            itemFacts(
                item,
                state,
                DownloadState.NotDownloaded,
                null,
                labels = ItemLabels(),
                askedAtHome = asked,
                waitingForVoices = waiting,
            ).filterIsInstance<ItemFact.WhoTalks>()

        assertEquals(listOf(ItemFact.WhoTalks(null, VoicesOutcome.TOO_SHORT)), whoTalksIn(listed))
        assertEquals(
            listOf(ItemFact.WhoTalks(null, null, waiting = true)),
            whoTalksIn(listed, asked = null, waiting = true),
        )
        assertEquals(emptyList<ItemFact>(), whoTalksIn(listed.copy(contentKind = MediaContentKind.MUSIC)))
    }

    @Test
    fun `a download in flight is on the page, in the same words as its row`() {
        val idle = itemFacts(listed, state, DownloadState.NotDownloaded, null)
        val running = DownloadState.Downloading(2_000, 10_000)
        val paused = DownloadState.Downloading(
            2_000,
            10_000,
            DownloadPhase.WaitingForSignal(sinceMs = 0, bytesKept = 2_000)
        )

        val whileRunning = itemFacts(listed, state, running, null)
        val whilePaused = itemFacts(listed, state, paused, null)

        assertEquals(ItemFact.NoCopy(KeptWhere.NotSaved), idle.single { it is ItemFact.NoCopy })
        assertEquals("not saved gives way to the running download", idle.size, whileRunning.size)
        assertEquals("not saved gives way to the paused download", idle.size, whilePaused.size)
        assertEquals(emptyList<ItemFact>(), (whileRunning + whilePaused).filterIsInstance<ItemFact.NoCopy>())
        assertEquals(
            ItemFact.Downloading(running.transfer(fromPi = false)),
            whileRunning.single { it is ItemFact.Downloading },
        )
        assertEquals(
            DownloadPhase.WaitingForSignal(sinceMs = 0, bytesKept = 2_000),
            (whilePaused.single { it is ItemFact.Downloading } as ItemFact.Downloading).transfer.hold,
        )
    }

    @Test
    fun `a finished or absent download adds no in-flight fact`() {
        val finished = itemFacts(listed, state, DownloadState.Downloaded("/x/v1.media"), 1_000)
        val none = itemFacts(listed, state, DownloadState.NotDownloaded, null)

        assertEquals(emptyList<ItemFact>(), finished.filterIsInstance<ItemFact.Downloading>())
        assertEquals(emptyList<ItemFact>(), none.filterIsInstance<ItemFact.Downloading>())
    }

    @Test
    fun `the file is told of a copy that is here, and not of one that failed`() {
        val came = WhatCame(DownloadRoute.YT_DLP, FetchedFormat(Carries.SOUND, "251", "webm", "opus", kbps = 128))
        val facts = DownloadFacts(soundOnly = true, endedAtMs = 5, came = came)

        fun files(offline: DownloadState) =
            itemFacts(listed, state, offline, null, download = facts).filterIsInstance<ItemFact.TheFile>()

        assertEquals(1, files(DownloadState.Downloaded("/x/v1.media", audioOnly = true)).size)
        assertEquals(emptyList<ItemFact>(), files(DownloadState.Failed("no space")))
    }

    @Test
    fun `the device an item is playing on or was played on is a fact, listed first, and none is left out`() {
        val mark = DeviceMark("lg-tv", "📺 LG TV", 0, DeviceMarkState.PLAYED)

        val with = itemFacts(listed, state, DownloadState.NotDownloaded, null, device = mark)
        val without = itemFacts(listed, state, DownloadState.NotDownloaded, null)

        assertEquals(ItemFact.Device(mark), with.first())
        assertEquals(without, with.drop(1))
        assertEquals(emptyList<ItemFact>(), without.filterIsInstance<ItemFact.Device>())
    }

    @Test
    fun `the other place an item has stands on its page, and without one the page is as it was`() {
        val place = OtherPlace(2_412_000, 3_600_000, device = "🔈 Soundbar")

        val with = itemFacts(listed, state, DownloadState.NotDownloaded, null, elsewhere = place)
        val without = itemFacts(listed, state, DownloadState.NotDownloaded, null)

        assertEquals(ItemFact.Elsewhere(place), with.first())
        assertEquals(without, with.drop(1))
    }

    @Test
    fun `a place reached on a device is a fact of its own, before the other place`() {
        val other = OtherPlace(720_000, 3_600_000)
        val reached = NotedPlace(2_412_000, 3_600_000, from = "🔈 Soundbar")

        val facts = itemFacts(
            listed,
            state,
            DownloadState.NotDownloaded,
            null,
            elsewhere = other,
            reached = reached,
        )

        assertEquals(
            listOf(ItemFact.ReachedThere(2_412_000, "🔈 Soundbar"), ItemFact.Elsewhere(other)),
            facts.take(2),
        )
    }

    @Test
    fun `a song says its album, and the counts come from what is playing`() {
        val song = listed.copy(
            contentKind = MediaContentKind.MUSIC,
            album = AlbumRef("a1", "Romano Plays Rodrigo"),
            viewsText = null
        )
        val playing = state.copy(skipSegments = listOf(SkipSegment(0.seconds, 1.seconds)))

        val facts = itemFacts(song, playing, DownloadState.NotDownloaded, null)

        assertEquals(ItemFact.Album("Romano Plays Rodrigo"), facts.single { it is ItemFact.Album })
        assertEquals(ItemFact.Kind(MediaContentKind.MUSIC, isVideo = true), facts.single { it is ItemFact.Kind })
        assertEquals(ItemFact.Skips(1), facts.single { it is ItemFact.Skips })
        assertEquals(emptyList<ItemFact>(), facts.filterIsInstance<ItemFact.Copy>())
    }

    @Test
    fun `with no queued item the playing state still gives what it has`() {
        val facts = itemFacts(
            null,
            state.copy(publishedText = "3 years ago", viewsText = "9 views"),
            DownloadState.NotDownloaded,
            null
        )

        assertEquals(ItemFact.Published(null, "3 years ago"), facts.first())
        assertEquals(ItemFact.Views("9 views"), facts.single { it is ItemFact.Views })
        assertEquals(ItemFact.By("Channel 4"), facts.single { it is ItemFact.By })
    }

    @Test
    fun `when neither the row nor the player knows the date, the watch page's is used`() {
        val page = java.time.Instant.parse("2026-10-15T00:00:00Z")
        val facts =
            itemFacts(
                null,
                state.copy(publishedAt = null, publishedText = null),
                DownloadState.NotDownloaded,
                null,
                page
            )

        assertEquals(ItemFact.Published(page, null), facts.first())
    }

    @Test
    fun `a Jellyfin film is a video in About this though it plays through the podcast handle`() {
        val film = listed.copy(
            id = MediaItemId("jellyfin:00112233445566778899aabbccddeeff"),
            sourceId = SourceId("jellyfin:films"),
        )

        val playing = state.copy(itemId = film.id, kind = MediaKind.PODCAST)
        val facts = itemFacts(film, playing, DownloadState.NotDownloaded, null)

        assertEquals(ItemFact.Kind(MediaContentKind.STANDARD, isVideo = true), facts.single { it is ItemFact.Kind })
        assertEquals(
            ItemFact.Copy(CopyLine(CopySays.ONLY_ON_PI, "Video")),
            facts.single { it is ItemFact.Copy || it is ItemFact.NoCopy },
        )
    }
}
