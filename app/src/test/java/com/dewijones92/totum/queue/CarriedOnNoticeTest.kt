package com.dewijones92.totum.queue

import com.dewijones92.totum.common.HttpUrl
import com.dewijones92.totum.data.history.fake.InMemoryPlayHistoryStore
import com.dewijones92.totum.data.queue.fake.InMemoryQueueStore
import com.dewijones92.totum.data.sponsorblock.SkipSegmentSource
import com.dewijones92.totum.domain.MediaItem
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.PlayHandle
import com.dewijones92.totum.domain.PlayableItem
import com.dewijones92.totum.domain.SourceId
import com.dewijones92.totum.innertube.history.fake.FakeYouTubeWatchHistory
import com.dewijones92.totum.playback.PlaybackController
import com.dewijones92.totum.playback.PlaybackEvent
import com.dewijones92.totum.playback.fake.FakePlaybackController
import com.dewijones92.totum.video.VideoPlaybackLauncher
import com.dewijones92.totum.video.VideoResolver
import com.dewijones92.totum.ytdlp.fake.FakeYtDlpEngine
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class CarriedOnNoticeTest {

    private val dispatcher = UnconfinedTestDispatcher()
    private val happened = MutableSharedFlow<PlaybackEvent>(extraBufferCapacity = 4)

    private inner class Controller(fake: FakePlaybackController) : PlaybackController by fake {
        override val events: Flow<PlaybackEvent> = happened
    }

    private val controller = Controller(FakePlaybackController())
    private val queue = PlaybackQueue(
        controller,
        VideoPlaybackLauncher(
            VideoResolver(FakeYtDlpEngine(), SkipSegmentSource { emptyList() }),
            controller,
            FakeYouTubeWatchHistory(),
            InMemoryPlayHistoryStore(),
        ),
        CoroutineScope(dispatcher),
        InMemoryQueueStore(),
    )

    @Test
    fun `a jump names the device it came from, and one from the account names none`() = runTest(dispatcher) {
        val heard = mutableListOf<QueueNotice>()
        backgroundScope.launch(dispatcher) { queue.notices.collect { heard += it } }
        val fromBar = ReachedOn("a", "🔈 Bar", insteadMs = 720_000)
        queue.origins = object : StartOrigins by StartOrigins.None {
            override fun of(id: MediaItemId, atMs: Long) = fromBar.takeIf { id.value == "a" && atMs == 2_400_000L }
        }

        happened.emit(PlaybackEvent.CarriedOn(MediaItemId("a"), 720_000, 2_400_000))
        happened.emit(PlaybackEvent.CarriedOn(MediaItemId("v"), 720_000, 1_500_000))

        assertEquals(
            listOf(QueueNotice.CarriedOn(2_400_000, fromBar), QueueNotice.CarriedOn(1_500_000, null)),
            heard,
        )
    }

    @Test
    fun `a start is announced once, and a switch in the middle of the item is not a start`() = runTest(dispatcher) {
        val starting = mutableListOf<String>()
        queue.origins = object : StartOrigins by StartOrigins.None {
            override fun starting(id: MediaItemId) {
                starting += id.value
            }
        }
        val episode = PlayableItem(
            MediaItem(
                MediaItemId("a"),
                SourceId("feed"),
                "a",
                publishedAt = null,
                duration = null,
                mediaUrl = HttpUrl.of("https://feed.test/a.mp3"),
            ),
            PlayHandle.Podcast(),
        )

        queue.playNow(episode)
        controller.seekTo(720_000)
        queue.switchCurrentMode(MediaItemId("a"))

        assertEquals(listOf("a"), starting)
    }
}
