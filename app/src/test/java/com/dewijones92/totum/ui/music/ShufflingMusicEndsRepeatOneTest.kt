package com.dewijones92.totum.ui.music

import com.dewijones92.totum.common.HttpUrl
import com.dewijones92.totum.common.Page
import com.dewijones92.totum.data.download.fake.FakeDownloadManager
import com.dewijones92.totum.data.history.fake.InMemoryPlayHistoryStore
import com.dewijones92.totum.data.queue.PlayPlacement
import com.dewijones92.totum.data.sponsorblock.SkipSegmentSource
import com.dewijones92.totum.domain.RepeatMode
import com.dewijones92.totum.innertube.history.fake.FakeYouTubeWatchHistory
import com.dewijones92.totum.innertube.music.MusicAlbum
import com.dewijones92.totum.innertube.music.MusicListing
import com.dewijones92.totum.innertube.music.MusicReleaseKind
import com.dewijones92.totum.innertube.music.MusicSong
import com.dewijones92.totum.innertube.music.fake.FakeYouTubeMusicCatalogue
import com.dewijones92.totum.music.ArtistShuffle
import com.dewijones92.totum.music.MusicRadio
import com.dewijones92.totum.playback.fake.FakePlaybackController
import com.dewijones92.totum.queue.PlaybackQueue
import com.dewijones92.totum.queue.QueueNotice
import com.dewijones92.totum.queue.RepeatOneRule
import com.dewijones92.totum.ui.common.MusicPage
import com.dewijones92.totum.video.VideoPlaybackLauncher
import com.dewijones92.totum.video.VideoResolver
import com.dewijones92.totum.ytdlp.fake.FakeYtDlpEngine
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test

/**
 * The report behind the rule: an album shuffle played its first track four times, because repeat "This one" was
 * still on from before. `StartingAGroupEndsRepeatOneTest` proves the rule on the queue; this proves the album page
 * and the artist page reach it, from the tap to what the queue holds.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class ShufflingMusicEndsRepeatOneTest {

    private val dispatcher = StandardTestDispatcher()
    private val listing = MusicListing("VLall", null)
    private var chosen = RepeatMode.ONE
    private val heard = mutableListOf<QueueNotice>()

    private val catalogue = FakeYouTubeMusicCatalogue(
        listingPages = mapOf(null to Page.last(listOf(song("s1"), song("s2")))),
        albumsById = mapOf(
            "MPREb_a" to MusicAlbum(
                "MPREb_a", "An album", "Someone", null, null, MusicReleaseKind.ALBUM, null, null, null, null,
                listOf(song("t1"), song("t2"), song("t3")),
            ),
        ),
    )

    @Before
    fun setUp() = Dispatchers.setMain(dispatcher)

    @After
    fun tearDown() = Dispatchers.resetMain()

    private fun song(id: String) =
        MusicSong(id, "song $id", "Someone", null, 120, null, HttpUrl.of("https://www.youtube.com/watch?v=$id"))

    private fun onAPhoneRepeatingOne(test: suspend TestScope.(PlaybackQueue, CoroutineScope) -> Unit) =
        runTest(dispatcher) {
            val work = CoroutineScope(coroutineContext + SupervisorJob())
            val controller = FakePlaybackController()
            val queue = PlaybackQueue(
                controller = controller,
                launcher = VideoPlaybackLauncher(
                    VideoResolver(FakeYtDlpEngine(), SkipSegmentSource { emptyList() }),
                    controller,
                    FakeYouTubeWatchHistory(),
                    InMemoryPlayHistoryStore(),
                ),
                scope = work,
                repeatOneOffForRun = RepeatOneRule({ chosen }, { false }) { chosen = it }::switchOffForRunOf,
            )
            backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { queue.notices.collect { heard += it } }
            test(queue, work)
            work.cancel()
        }

    private fun TestScope.albumPage(queue: PlaybackQueue, work: CoroutineScope): MusicAlbumViewModel =
        MusicAlbumViewModel(
            MusicPage.Album("MPREb_a", title = "An album", artist = "Someone"),
            catalogue,
            queue,
            FakeDownloadManager(),
            MusicRadio(catalogue, queue, work),
            work,
        ).also { advanceUntilIdle() }

    private fun PlaybackQueue.ids() = state.value.entries.map { it.item.item.id.value }.toSet()

    @Test
    fun `shuffling an album from its page switches repeat one off and says which album`() =
        onAPhoneRepeatingOne { queue, work ->
            albumPage(queue, work).shuffle(startAtRandom = false)
            advanceUntilIdle()

            assertEquals(RepeatMode.OFF, chosen)
            assertEquals(listOf<QueueNotice>(QueueNotice.RepeatOneOff("An album")), heard)
            assertEquals(setOf("t1", "t2", "t3"), queue.ids())
        }

    @Test
    fun `playing an album from its page switches it off too`() = onAPhoneRepeatingOne { queue, work ->
        albumPage(queue, work).play()
        advanceUntilIdle()

        assertEquals(RepeatMode.OFF, chosen)
        assertEquals(listOf<QueueNotice>(QueueNotice.RepeatOneOff("An album")), heard)
    }

    @Test
    fun `an album put at the end of a queue that is playing leaves repeat one on`() =
        onAPhoneRepeatingOne { queue, work ->
            val page = albumPage(queue, work)
            page.play()
            advanceUntilIdle()
            chosen = RepeatMode.ONE
            heard.clear()

            page.shuffle(startAtRandom = false, placement = PlayPlacement.END)
            advanceUntilIdle()

            assertEquals(RepeatMode.ONE, chosen)
            assertEquals(emptyList<QueueNotice>(), heard.filterIsInstance<QueueNotice.RepeatOneOff>())
        }

    @Test
    fun `shuffling all of an artist's songs from their page switches repeat one off`() =
        onAPhoneRepeatingOne { queue, work ->
            val page = ArtistSongsViewModel(
                MusicPage.ArtistSongs(listing, "Someone"),
                catalogue,
                queue,
                ArtistShuffle(catalogue, queue, recent = null),
                work,
            )
            advanceUntilIdle()

            page.shuffle(startAtRandom = false) {}
            advanceUntilIdle()

            assertEquals(RepeatMode.OFF, chosen)
            assertEquals(listOf<QueueNotice>(QueueNotice.RepeatOneOff("Someone · All songs")), heard)
            assertEquals(setOf("s1", "s2"), queue.ids())
        }
}
