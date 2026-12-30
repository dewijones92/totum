package com.dewijones92.totum.queue

import com.dewijones92.totum.common.HttpUrl
import com.dewijones92.totum.data.history.fake.InMemoryPlayHistoryStore
import com.dewijones92.totum.data.sponsorblock.SkipSegmentSource
import com.dewijones92.totum.domain.MediaItem
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.PlayHandle
import com.dewijones92.totum.domain.PlayableItem
import com.dewijones92.totum.domain.SourceId
import com.dewijones92.totum.innertube.history.fake.FakeYouTubeWatchHistory
import com.dewijones92.totum.playback.PlaybackProblem
import com.dewijones92.totum.playback.TrackKind
import com.dewijones92.totum.playback.fake.FakePlaybackController
import com.dewijones92.totum.video.VideoPlaybackLauncher
import com.dewijones92.totum.video.VideoResolver
import com.dewijones92.totum.ytdlp.fake.FakeYtDlpEngine
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class AnUnplayableVideoSaysWhyTest {

    private val dispatcher = StandardTestDispatcher()
    private val controller = FakePlaybackController()

    private fun queue(listening: Boolean = false) = PlaybackQueue(
        controller = controller,
        launcher = VideoPlaybackLauncher(
            VideoResolver(FakeYtDlpEngine(), SkipSegmentSource { emptyList() }),
            controller,
            FakeYouTubeWatchHistory(),
            InMemoryPlayHistoryStore(),
        ),
        scope = CoroutineScope(dispatcher),
        audioPreferred = { listening },
    )

    private fun film(extension: String = "mkv") = PlayableItem(
        item = MediaItem(
            id = MediaItemId("jellyfin:00112233445566778899aabbccddeeff"),
            sourceId = SourceId("jellyfin:films"),
            title = "21 Quill Street",
            publishedAt = null,
            duration = null,
            mediaUrl = HttpUrl.of("https://pi.example/jellyfin/stream/00112233445566778899aabbccddeeff.$extension"),
        ),
        handle = PlayHandle.Podcast(),
    )

    private val tenBitHevc = PlaybackProblem.CannotDecode(TrackKind.VIDEO, "HEVC 10-bit", "ERROR_CODE_DECODING_FAILED")

    private suspend fun kotlinx.coroutines.test.TestScope.failing(
        queue: PlaybackQueue,
        problem: PlaybackProblem,
        hasSound: Boolean = true,
    ): List<RefusedTap> {
        val taps = mutableListOf<RefusedTap>()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { queue.refusedTaps.toList(taps) }
        advanceUntilIdle()
        dispatcher.scheduler.advanceUntilIdle()
        queue.playNow(film())
        advanceUntilIdle()
        controller.failToPlay(problem, hasSound)
        dispatcher.scheduler.advanceUntilIdle()
        advanceUntilIdle()
        return taps
    }

    @Test
    fun `a video the phone cannot decode is told to the user with its codec, and its sound plays`() = runTest {
        val taps = failing(queue(), tenBitHevc)

        assertEquals("21 Quill Street", taps.single().title)
        assertEquals(tenBitHevc, taps.single().problem)
        assertEquals("jellyfin:00112233445566778899aabbccddeeff", taps.single().item?.item?.id?.value)
        assertEquals(true, taps.single().soundPlays)
        assertEquals(true, controller.lastAudioOnly)
    }

    @Test
    fun `a film with no sound is told, and nothing of it plays`() = runTest {
        assertToldAndNothingPlays(tenBitHevc, failing(queue(), tenBitHevc, hasSound = false))
    }

    @Test
    fun `a sound the phone cannot decode is told, and the sound alone would not help`() = runTest {
        val sound = PlaybackProblem.CannotDecode(TrackKind.AUDIO, "E-AC-3", "ERROR_CODE_DECODING_FAILED")

        assertToldAndNothingPlays(sound, failing(queue(), sound))
    }

    @Test
    fun `a film that plays without sound is told, and goes on as it is`() = runTest {
        val silent = PlaybackProblem.NoDecoderForSound("AC-4", instead = null)

        assertToldAndNothingPlays(silent, failing(queue(), silent, hasSound = false))
    }

    @Test
    fun `any other failure with no recovery is told with its error name`() = runTest {
        val other = PlaybackProblem.Failed("ERROR_CODE_IO_FILE_NOT_FOUND")

        assertToldAndNothingPlays(other, failing(queue(), other, hasSound = false))
    }

    @Test
    fun `while already listening a failure does not try the sound again`() = runTest {
        assertToldAndNothingPlays(tenBitHevc, failing(queue(listening = true), tenBitHevc))
    }

    private fun assertToldAndNothingPlays(problem: PlaybackProblem, taps: List<RefusedTap>) {
        assertEquals("21 Quill Street", taps.single().title)
        assertEquals(problem, taps.single().problem)
        assertEquals(false, taps.single().soundPlays)
        assertEquals("nothing else was started", 1, controller.played.size)
    }
}
