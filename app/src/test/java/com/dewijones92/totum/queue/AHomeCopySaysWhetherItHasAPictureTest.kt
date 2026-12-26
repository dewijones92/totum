package com.dewijones92.totum.queue

import com.dewijones92.totum.common.HttpUrl
import com.dewijones92.totum.data.history.fake.InMemoryPlayHistoryStore
import com.dewijones92.totum.data.sponsorblock.SkipSegmentSource
import com.dewijones92.totum.domain.HomeCopy
import com.dewijones92.totum.domain.MediaItem
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.Picture
import com.dewijones92.totum.domain.PlayHandle
import com.dewijones92.totum.domain.PlayableItem
import com.dewijones92.totum.domain.SourceId
import com.dewijones92.totum.innertube.history.fake.FakeYouTubeWatchHistory
import com.dewijones92.totum.playback.fake.FakePlaybackController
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

@OptIn(ExperimentalCoroutinesApi::class)
class AHomeCopySaysWhetherItHasAPictureTest {

    private val dispatcher = StandardTestDispatcher()
    private val controller = FakePlaybackController()

    private fun queue(soundOnly: Boolean) = PlaybackQueue(
        controller = controller,
        launcher = VideoPlaybackLauncher(
            VideoResolver(FakeYtDlpEngine(), SkipSegmentSource { emptyList() }),
            controller,
            FakeYouTubeWatchHistory(),
            InMemoryPlayHistoryStore(),
        ),
        scope = CoroutineScope(dispatcher),
        atHome = { HomeCopy(addressOf(it), audioOnly = soundOnly) },
    )

    private fun addressOf(film: PlayableItem) =
        HttpUrl.of("https://home.test/fetch/files?id=" + film.item.id.value.replace(":", "%3A"))

    private fun film(index: Int) = PlayableItem(
        item = MediaItem(
            id = MediaItemId("torrent:ab12:$index"),
            sourceId = SourceId("torrent"),
            title = "Film $index",
            publishedAt = null,
            duration = null,
            mediaUrl = HttpUrl.of("https://home.test/torrents/film-$index.mkv"),
        ),
        handle = PlayHandle.Podcast(),
    )

    @Test
    fun `the player is told whether a film saved at home has its picture, played now or put in line`() =
        runTest(dispatcher) {
            for ((soundOnly, picture) in listOf(false to Picture.YES, true to Picture.NO)) {
                val queue = queue(soundOnly)
                queue.playAll(listOf(film(0), film(1)))
                advanceUntilIdle()

                assertEquals(addressOf(film(0)), controller.lastItem?.mediaUrl)
                assertEquals("played, sound only: $soundOnly", picture, controller.lastPicture)

                assertTrue(queue.armNext(allowStream = true))

                assertEquals(addressOf(film(1)), controller.armedItem?.mediaUrl)
                assertEquals("in line, sound only: $soundOnly", picture, controller.armedPicture)
            }
        }
}
