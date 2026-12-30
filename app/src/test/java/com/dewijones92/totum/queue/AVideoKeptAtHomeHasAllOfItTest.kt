package com.dewijones92.totum.queue

import com.dewijones92.totum.common.HttpUrl
import com.dewijones92.totum.common.SubtitleFormat
import com.dewijones92.totum.common.SubtitleTrack
import com.dewijones92.totum.data.history.fake.InMemoryPlayHistoryStore
import com.dewijones92.totum.data.sponsorblock.SkipSegmentSource
import com.dewijones92.totum.domain.HomeCopy
import com.dewijones92.totum.domain.MediaItem
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.PlayHandle
import com.dewijones92.totum.domain.PlayableItem
import com.dewijones92.totum.domain.SkipSegment
import com.dewijones92.totum.domain.SourceId
import com.dewijones92.totum.innertube.history.fake.FakeYouTubeWatchHistory
import com.dewijones92.totum.playback.fake.FakePlaybackController
import com.dewijones92.totum.video.CaptionsBeside
import com.dewijones92.totum.video.VideoPlaybackLauncher
import com.dewijones92.totum.video.VideoResolver
import com.dewijones92.totum.ytdlp.fake.FakeYtDlpEngine
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.time.Duration.Companion.seconds

/** A video that the home server keeps skips what a stream of it skips, and has its captions. So has what follows it. */
@OptIn(ExperimentalCoroutinesApi::class)
class AVideoKeptAtHomeHasAllOfItTest {

    private val dispatcher = StandardTestDispatcher()
    private val controller = FakePlaybackController()
    private val sponsor = listOf(SkipSegment(10.seconds, 30.seconds))
    private val askedForSkips = mutableListOf<PlayableItem>()
    private val askedForCaptions = mutableListOf<PlayableItem>()

    private fun queue(
        listening: Boolean = false,
        soundOnlyCopy: Boolean = false,
        beside: List<SubtitleTrack> = emptyList(),
        isAtHome: Boolean = true,
    ) = PlaybackQueue(
        controller = controller,
        launcher = VideoPlaybackLauncher(
            VideoResolver(FakeYtDlpEngine(), SkipSegmentSource { emptyList() }),
            controller,
            FakeYouTubeWatchHistory(),
            InMemoryPlayHistoryStore(),
            captionsBeside = CaptionsBeside(
                inAFile = { beside },
                ofHomeCopy = { item ->
                    askedForCaptions += item
                    listOf(captions("en"))
                },
            ),
        ),
        scope = CoroutineScope(dispatcher),
        audioPreferred = { listening },
        atHome = { item -> HomeCopy(homeOf(item), audioOnly = soundOnlyCopy).takeIf { isAtHome } },
        newerSkips = { item ->
            askedForSkips += item
            sponsor
        },
    )

    @Test
    fun `its sponsor parts are skipped`() = runTest(dispatcher) {
        queue().playAll(listOf(video(0)))
        advanceUntilIdle()

        assertEquals(homeOf(video(0)), controller.lastItem?.mediaUrl)
        assertEquals(sponsor, controller.state.value?.skipSegments)
        assertEquals("the video is looked up, not the address at home", listOf(video(0)), askedForSkips)
    }

    @Test
    fun `it has captions`() = runTest(dispatcher) {
        queue().playAll(listOf(video(0)))
        advanceUntilIdle()

        assertEquals(listOf("en"), controller.state.value?.subtitles?.map { it.languageCode })
        assertEquals(listOf(video(0)), askedForCaptions)
    }

    @Test
    fun `without its picture nobody looks captions up, and the sponsor parts are skipped all the same`() =
        runTest(dispatcher) {
            queue(listening = true).playAll(listOf(video(0)))
            advanceUntilIdle()
            queue(soundOnlyCopy = true).playAll(listOf(video(1)))
            advanceUntilIdle()

            assertTrue(askedForCaptions.isEmpty())
            assertEquals(listOf(video(0), video(1)), askedForSkips)
            assertEquals(sponsor, controller.state.value?.skipSegments)
        }

    @Test
    fun `one that waits in line has both before it starts`() = runTest(dispatcher) {
        val queue = queue()
        queue.playAll(listOf(video(0), video(1)))
        advanceUntilIdle()

        assertTrue(queue.armNext(allowStream = true))

        assertEquals(homeOf(video(1)), controller.armedItem?.mediaUrl)
        assertEquals(sponsor, controller.armedSkipSegments)
        assertEquals(listOf("en"), controller.armedSubtitles.map { it.languageCode })
    }

    @Test
    fun `a film that follows without a gap keeps the captions from the file beside it`() = runTest(dispatcher) {
        val queue = queue(beside = listOf(captions("cy")), isAtHome = false)
        queue.playAll(listOf(film(0), film(1)))
        advanceUntilIdle()
        assertEquals(listOf("cy"), controller.state.value?.subtitles?.map { it.languageCode })

        assertTrue(queue.armNext(allowStream = true))

        assertEquals(listOf("cy"), controller.armedSubtitles.map { it.languageCode })
        assertTrue("it is no copy at home", askedForCaptions.isEmpty() && askedForSkips.isEmpty())
    }

    private fun homeOf(item: PlayableItem) = HttpUrl.of("https://home.test/fetch/files?id=${item.item.id.value.last()}")

    private fun captions(language: String) = SubtitleTrack(
        language,
        language,
        HttpUrl.of("https://captions.test/$language.srt"),
        autoGenerated = false,
        SubtitleFormat.SRT,
    )

    private fun video(index: Int): PlayableItem {
        val watch = HttpUrl.of("https://www.youtube.com/watch?v=abc123def4$index")
        return PlayableItem(item("abc123def4$index", "youtube", watch), PlayHandle.Video(watch))
    }

    private fun film(index: Int) = PlayableItem(
        item("torrent:ab12:$index", "torrent", HttpUrl.of("https://home.test/torrents/film-$index.mkv")),
        PlayHandle.Podcast(),
    )

    private fun item(id: String, source: String, url: HttpUrl) =
        MediaItem(MediaItemId(id), SourceId(source), "Item $id", publishedAt = null, duration = null, mediaUrl = url)
}
