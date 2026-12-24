package com.dewijones92.totum.pins

import com.dewijones92.totum.common.HttpUrl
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
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class PinHoldingsTest {

    private val show = Pin.Show(FEED, FEED, "A show", null)
    private val album = Pin.Album("MPREb_one", "An album", null)

    private val episodes = MutableStateFlow<List<MediaItem>>(emptyList())
    private val downloaded = MutableStateFlow<List<DownloadedMedia>>(emptyList())
    private val downloads = MutableStateFlow<Map<MediaItemId, DownloadState>>(emptyMap())
    private val plays = MutableStateFlow<Map<MediaItemId, PlayState>>(emptyMap())

    private fun episode(id: String, feed: String = FEED) = MediaItem(
        id = MediaItemId(id),
        sourceId = SourceId(feed),
        title = "Episode $id",
        publishedAt = null,
        duration = null,
        mediaUrl = HttpUrl.of("https://show.test/$id.mp3"),
    )

    private fun song(id: String, albumId: String?) = DownloadedMedia(
        playable = MediaItem(
            id = MediaItemId(id),
            sourceId = SourceId("yt"),
            title = "Song $id",
            publishedAt = null,
            duration = null,
            mediaUrl = HttpUrl.of("https://www.youtube.com/watch?v=$id"),
            contentKind = MediaContentKind.MUSIC,
            album = AlbumRef(albumId, "An album"),
        ).asPlayable(),
        localPath = "/$id.m4a",
        audioOnly = true,
    )

    private fun TestScope.told(pin: Pin): List<PinHolding?> {
        val dispatcher = UnconfinedTestDispatcher(testScheduler)
        val holdings = PinHoldings(episodes, downloaded, downloads, plays, backgroundScope, dispatcher)
        val said = mutableListOf<PinHolding?>()
        backgroundScope.launch(dispatcher) { holdings.of(pin)!!.collect { said += it } }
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

    @Test
    fun `a show nobody follows has no stored episodes, so nothing is said`() = runTest {
        episodes.value = listOf(episode("other", feed = "elsewhere"))

        assertEquals(listOf(null), told(show))
    }

    @Test
    fun `an album says how many of its songs are here, and nothing when none are`() = runTest {
        val said = told(album)
        assertEquals(listOf(null), said)

        downloaded.value =
            listOf(song("a", "MPREb_one"), song("b", "MPREb_one"), song("c", "MPREb_two"), song("d", null))
        testScheduler.runCurrent()

        assertEquals(PinHolding.OnlyHere(2), said.last())
    }

    @Test
    fun `a pin whose contents are not on the phone has nothing to watch`() = runTest {
        val holdings = PinHoldings(episodes, downloaded, downloads, plays, backgroundScope)

        assertNull(holdings.of(Pin.Playlist("PLx", "A playlist", null, music = false)))
        assertNull(holdings.of(Pin.Radio(null, "RD1", "A radio", null)))
        assertNull(holdings.of(Pin.Artist("UCx", "An artist", null, radioPlaylistId = null)))
    }

    private companion object {
        const val FEED = "https://show.test/feed.xml"
    }
}
