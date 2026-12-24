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
import com.dewijones92.totum.playback.fake.FakePlaybackController
import com.dewijones92.totum.video.PictureLimit
import com.dewijones92.totum.video.VideoPlaybackLauncher
import com.dewijones92.totum.video.VideoResolver
import com.dewijones92.totum.ytdlp.fake.FakeYtDlpEngine
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class AFilmBeyondThisDeviceIsWarnedAboutTest {

    private val dispatcher = StandardTestDispatcher()
    private val controller = FakePlaybackController()
    private val launcher = VideoPlaybackLauncher(
        VideoResolver(FakeYtDlpEngine(), SkipSegmentSource { emptyList() }),
        controller,
        FakeYouTubeWatchHistory(),
        InMemoryPlayHistoryStore(),
    )
    private val limit = PictureLimit("HEVC 10-bit", 3840, 2160, 1080)
    private var listening = false
    private var casting = false

    private fun queue() = PlaybackQueue(
        controller,
        launcher,
        CoroutineScope(dispatcher),
        InMemoryQueueStore(),
        audioPreferred = { listening },
        limitOf = { item -> limit.takeIf { item.id.value == "jellyfin:big" } },
        pictureIsElsewhere = { casting },
    )

    private fun film(id: String) = PlayableItem(
        MediaItem(
            id = MediaItemId(id),
            sourceId = SourceId("jellyfin:films"),
            title = id,
            publishedAt = null,
            duration = null,
            mediaUrl = HttpUrl.of("https://home.example/$id.mkv"),
        ),
        PlayHandle.Podcast(),
    )

    private fun TestScope.noticesOf(q: PlaybackQueue): List<QueueNotice> {
        val heard = mutableListOf<QueueNotice>()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { q.notices.collect { heard += it } }
        return heard
    }

    @Test
    fun `the warning comes as the film starts, and it still starts`() = runTest(dispatcher) {
        val q = queue()
        val heard = noticesOf(q)

        assertTrue(q.playNow(film("jellyfin:big")))
        advanceUntilIdle()

        assertEquals(listOf(QueueNotice.BeyondThisDevice(limit)), heard)
        assertEquals("jellyfin:big", q.nowPlaying.value?.item?.id?.value)
    }

    @Test
    fun `a film this phone is casting to a TV is not judged by the phone's own decoder`() = runTest(dispatcher) {
        val q = queue()
        val heard = noticesOf(q)
        casting = true

        q.playNow(film("jellyfin:big"))
        advanceUntilIdle()

        assertTrue(heard.toString(), heard.isEmpty())
    }

    @Test
    fun `a film it can show, or one only listened to, says nothing`() = runTest(dispatcher) {
        val q = queue()
        val heard = noticesOf(q)

        q.playNow(film("jellyfin:small"))
        listening = true
        q.playNow(film("jellyfin:big"))
        advanceUntilIdle()

        assertTrue(heard.toString(), heard.isEmpty())
    }
}
