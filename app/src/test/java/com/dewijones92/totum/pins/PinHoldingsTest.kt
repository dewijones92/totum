package com.dewijones92.totum.pins

import com.dewijones92.totum.common.HttpUrl
import com.dewijones92.totum.data.backup.toBackup
import com.dewijones92.totum.data.home.HomeJob
import com.dewijones92.totum.data.home.HomeJobState
import com.dewijones92.totum.data.home.PiKnowledge
import com.dewijones92.totum.domain.AlbumRef
import com.dewijones92.totum.domain.DownloadState
import com.dewijones92.totum.domain.DownloadedMedia
import com.dewijones92.totum.domain.MediaContentKind
import com.dewijones92.totum.domain.MediaItem
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.OfflineCount
import com.dewijones92.totum.domain.PlayState
import com.dewijones92.totum.domain.SourceId
import com.dewijones92.totum.domain.asPlayable
import com.dewijones92.totum.stars.accountPlaylistSource
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.descriptors.elementNames
import org.junit.Assert.assertEquals
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class PinHoldingsTest {

    private val show = Pin.Show(FEED, FEED, "A show", null)
    private val album = Pin.Album("MPREb_one", "An album", null)

    private val episodes = MutableStateFlow<List<MediaItem>>(emptyList())
    private val downloaded = MutableStateFlow<List<DownloadedMedia>>(emptyList())
    private val downloads = MutableStateFlow<Map<MediaItemId, DownloadState>>(emptyMap())
    private val knowledge = MutableStateFlow<PiKnowledge>(PiKnowledge.NoPi)
    private val plays = MutableStateFlow<Map<MediaItemId, PlayState>>(emptyMap())

    private fun episode(id: String, feed: String = FEED) = MediaItem(
        id = MediaItemId(id),
        sourceId = SourceId(feed),
        title = "Episode $id",
        publishedAt = null,
        duration = null,
        mediaUrl = HttpUrl.of("https://show.test/$id.mp3"),
    )

    private fun song(id: String, albumId: String?, by: String? = null) = DownloadedMedia(
        playable = MediaItem(
            id = MediaItemId(id),
            sourceId = SourceId("yt"),
            title = "Song $id",
            publishedAt = null,
            duration = null,
            mediaUrl = HttpUrl.of("https://www.youtube.com/watch?v=$id"),
            contentKind = MediaContentKind.MUSIC,
            album = AlbumRef(albumId, "An album"),
            author = by,
        ).asPlayable(),
        localPath = "/$id.m4a",
        audioOnly = true,
    )

    private fun TestScope.told(pin: Pin): List<PinHolding> {
        val dispatcher = UnconfinedTestDispatcher(testScheduler)
        val holdings = PinHoldings(episodes, downloaded, downloads, plays, knowledge, backgroundScope, dispatcher)
        val said = mutableListOf<PinHolding>()
        backgroundScope.launch(dispatcher) { holdings.of(pin).collect { said += it } }
        testScheduler.runCurrent()
        return said
    }

    @Test
    fun `a show says how many of its stored episodes are here and how many are unplayed`() = runTest {
        episodes.value = listOf(episode("1"), episode("2"), episode("3"), episode("other", feed = "elsewhere"))
        downloads.value = mapOf(
            MediaItemId("1") to DownloadState.Downloaded("/1.mp3", audioOnly = true),
            MediaItemId("2") to DownloadState.Downloading(1, 100),
            MediaItemId("other") to DownloadState.Downloaded("/o.mp3"),
        )
        plays.value = mapOf(
            MediaItemId("1") to PlayState.Played,
            MediaItemId("2") to PlayState.InProgress(1_000, 60_000),
        )

        assertEquals(
            PinHolding.Whole(OfflineCount(total = 3, downloaded = 1, inProgress = 1), unplayed = 2),
            told(show).last(),
        )
    }

    @Test
    fun `a download getting further, or a position being saved, does not redraw the card`() = runTest {
        val id = MediaItemId("1")
        episodes.value = listOf(episode("1"))
        val said = told(show)
        downloads.value = mapOf(id to DownloadState.Downloading(1, 100))
        plays.value = mapOf(id to PlayState.InProgress(1_000, 60_000))
        testScheduler.runCurrent()
        val before = said.size

        (2L..50L).forEach {
            downloads.value = mapOf(id to DownloadState.Downloading(it, 100))
            plays.value = mapOf(id to PlayState.InProgress(it * 1_000, 60_000))
            testScheduler.runCurrent()
        }
        assertEquals(before, said.size)

        downloads.value = mapOf(id to DownloadState.Downloaded("/1.mp3"))
        plays.value = mapOf(id to PlayState.Played)
        testScheduler.runCurrent()
        assertEquals(PinHolding.Whole(OfflineCount(1, 1, 0), unplayed = 0), said.last())
    }

    private fun onThePi(vararg items: DownloadedMedia, state: HomeJobState = HomeJobState.DONE) {
        val jobs = items.map { HomeJob(it.item.id.value, it.playable.toBackup(), state, audioOnly = true) }
        knowledge.value = PiKnowledge.Heard(jobs.associateBy { MediaItemId(it.id) }, fromDisk = false)
    }

    @Test
    fun `a show nobody follows says how many of its episodes are kept, and that none is when none is`() = runTest {
        episodes.value = listOf(episode("other", feed = "elsewhere"))
        val said = told(show)
        assertEquals(listOf(PinHolding.OnlyHere(phone = 0, pi = 0, songs = false)), said)

        downloaded.value = listOf(DownloadedMedia(episode("1").asPlayable(), "/1.mp3", audioOnly = true))
        testScheduler.runCurrent()

        assertEquals(PinHolding.OnlyHere(phone = 1, pi = 0, songs = false), said.last())
    }

    @Test
    fun `a followed show counts the episodes on the Pi`() = runTest {
        episodes.value = listOf(episode("1"), episode("2"))
        val onPi = DownloadedMedia(episode("2").asPlayable(), "/2.mp3", audioOnly = true)
        onThePi(onPi)

        assertEquals(PinHolding.Whole(OfflineCount(2, 0, 0), unplayed = 2, onPi = 1), told(show).last())
    }

    @Test
    fun `an album says how many of its songs are kept, and that none is when none is`() = runTest {
        val said = told(album)
        assertEquals(listOf(PinHolding.OnlyHere(phone = 0, pi = 0, songs = true)), said)

        downloaded.value = listOf(song("a", "MPREb_one"), song("b", "MPREb_one"), song("c", "MPREb_two"))
        onThePi(song("a", "MPREb_one"))
        testScheduler.runCurrent()

        assertEquals(PinHolding.OnlyHere(phone = 2, pi = 1, songs = true), said.last())
    }

    @Test
    fun `a song whose album has no id is counted by the album's title`() = runTest {
        downloaded.value = listOf(song("a", null))

        assertEquals(PinHolding.OnlyHere(phone = 1, pi = 0, songs = true), told(album).last())
        assertEquals(
            PinHolding.OnlyHere(phone = 0, pi = 0, songs = true),
            told(album.copy(browseId = "MPREb_other", title = "Another album")).last(),
        )
    }

    @Test
    fun `an artist counts the songs they share with others, on the phone and on the Pi`() = runTest {
        downloaded.value = listOf(song("a", null, by = "Ann Lute, Bo Harp"), song("b", null, by = "Cy Drum"))
        onThePi(song("c", null, by = "Bo Harp"))
        val both = PinHolding.OnlyHere(phone = 1, pi = 1, songs = true)

        assertEquals(both, told(Pin.Artist("UCx", "Bo Harp", null, radioPlaylistId = null)).last())
        assertEquals(both, told(Pin.ArtistSongs("VLx", null, "Bo Harp", null)).last())
    }

    @Test
    fun `a shuffle counts what is kept from all its sources`() = runTest {
        downloaded.value = listOf(
            DownloadedMedia(episode("1").asPlayable(), "/1.mp3", audioOnly = true),
            song("v", null, by = "A channel"),
            song("w", null, by = "Someone else"),
        )
        val sources = listOf(
            PinnedSource(feed = true, FEED, "A show", FEED, artUrl = null),
            PinnedSource(feed = false, "UCy", "A channel", "https://www.youtube.com/channel/UCy", artUrl = null),
        )

        assertEquals(
            PinHolding.OnlyHere(phone = 2, pi = 0, songs = false),
            told(Pin.ShuffleAllOf("all", "Shuffle all", null, sources, includeShorts = false)).last(),
        )
    }

    @Test
    fun `a job the Pi has not finished is not a copy`() = runTest {
        onThePi(song("a", "MPREb_one"), state = HomeJobState.DOWNLOADING)

        assertEquals(PinHolding.OnlyHere(phone = 0, pi = 0, songs = true), told(album).last())
    }

    @Test
    fun `an account playlist counts what was saved from it, and never says none`() = runTest {
        val playlist = Pin.Playlist("VLPLone", "Songs for a walk", null, music = true)
        val said = told(playlist)
        assertEquals(listOf<PinHolding>(PinHolding.CannotTell), said)

        fun from(id: String, browseId: String) = song(id, null).let {
            val item = it.item.copy(sourceId = accountPlaylistSource(browseId))
            it.copy(playable = item.asPlayable())
        }
        downloaded.value = listOf(from("a", "VLPLone"), from("b", "VLPLone"), from("c", "VLPLtwo"))
        onThePi(from("a", "VLPLone"))
        testScheduler.runCurrent()

        assertEquals(PinHolding.OnlyHere(phone = 2, pi = 1, songs = true), said.last())
    }

    @OptIn(ExperimentalSerializationApi::class)
    @Test
    fun `every kind of pin has an answer, and one that cannot be known says so`() = runTest {
        val kinds = Pin.serializer().descriptor.getElementDescriptor(1).elementNames.toSet()
        assertEquals("a new kind of pin needs a sample here", kinds, EveryPin.byKind.keys)

        EveryPin.byKind.forEach { (kind, pin) -> assertEquals(kind, 1, told(pin).size) }
        assertEquals(listOf(PinHolding.CannotTell), told(EveryPin.byKind.getValue("playlist")))
        listOf("radio", "discover").forEach { kind ->
            assertEquals(kind, listOf(PinHolding.Streams), told(EveryPin.byKind.getValue(kind)))
        }
    }

    private companion object {
        const val FEED = "https://show.test/feed.xml"
    }
}
