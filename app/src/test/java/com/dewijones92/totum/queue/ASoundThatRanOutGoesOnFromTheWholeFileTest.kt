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
import com.dewijones92.totum.playback.BrokenStreams
import com.dewijones92.totum.playback.StreamFailure
import com.dewijones92.totum.playback.StreamFailure.Reason
import com.dewijones92.totum.playback.StreamRecovery
import com.dewijones92.totum.playback.fake.FakePlaybackController
import com.dewijones92.totum.video.VideoPlaybackLauncher
import com.dewijones92.totum.video.VideoResolver
import com.dewijones92.totum.ytdlp.fake.FakeYtDlpEngine
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

/** The real queue and the real recovery together, for a film whose sound the home server makes into a stream. */
@OptIn(ExperimentalCoroutinesApi::class)
class ASoundThatRanOutGoesOnFromTheWholeFileTest {

    private val controller = FakePlaybackController()
    private val addresses = mutableListOf<String?>()
    private var movedOn = 0
    private var told = 0

    private suspend fun TestScope.playing(item: PlayableItem = film(), listening: Boolean = true): PlaybackQueue {
        val queue = PlaybackQueue(
            controller = controller,
            launcher = VideoPlaybackLauncher(
                VideoResolver(FakeYtDlpEngine(), SkipSegmentSource { emptyList() }),
                controller,
                FakeYouTubeWatchHistory(),
                InMemoryPlayHistoryStore(),
            ),
            scope = backgroundScope,
            audioPreferred = { listening },
        )
        StreamRecovery(
            broken = BrokenStreams(controller.streamFailures, controller.jumps),
            replay = { queue.replayCurrent(it) },
            nothingIsLeft = { movedOn++ },
            playWithoutTheStream = queue::playCurrentWithoutItsStream,
            playWithoutThePicture = queue::playCurrentWithoutThePicture,
            playTheWholeFile = { at -> queue.playCurrentFromItsWholeFile(at).also { if (it) told++ } },
            freshStarts = queue.freshStarts,
            onSabrStalled = {},
            awaitNetwork = {},
            scope = backgroundScope,
            backoffMs = 0,
        ).start()
        runCurrent()
        queue.playNow(item)
        settle()
        return queue
    }

    private fun TestScope.settle() {
        advanceUntilIdle()
        runCurrent()
        addresses += controller.lastItem?.mediaUrl?.value
    }

    private suspend fun TestScope.fails(reason: Reason, at: Long = PLACE) {
        controller.failStream(StreamFailure(FILM, at, reason))
        settle()
    }

    @Test
    fun `a sound that ran out goes on from the film at the listener's place, with the picture off`() = runTest {
        playing()

        fails(Reason.SoundOnlyRanOut)

        assertEquals(listOf<String?>(SOUND, WHOLE), addresses)
        assertEquals(PLACE, controller.lastStartPositionMs)
        assertEquals(true, controller.lastAudioOnly)
        assertEquals(1 to 0, told to movedOn)
    }

    @Test
    fun `when the film fails too it is given up on, and nothing goes back to the sound`() = runTest {
        playing()
        fails(Reason.SoundOnlyRanOut)

        repeat(FAR_MORE_THAN_THE_BUDGET) { if (movedOn == 0) fails(Reason.Unreachable) }

        assertEquals("it never gave up", 1, movedOn)
        assertEquals(listOf<String?>(SOUND), addresses.filter { it != WHOLE })
        assertEquals("said once", 1, told)
    }

    @Test
    fun `a sound that only cannot be reached is asked for again, and never becomes the film`() =
        neverBecomesTheFilmAfter(Reason.Unreachable)

    @Test
    fun `a sound whose address the home server refuses is asked for again, and never becomes the film`() =
        neverBecomesTheFilmAfter(Reason.Expired)

    private fun neverBecomesTheFilmAfter(reason: Reason) = runTest {
        playing()

        repeat(FAR_MORE_THAN_THE_BUDGET) { if (movedOn == 0) fails(reason) }

        assertEquals(1, movedOn)
        assertEquals(setOf<String?>(SOUND), addresses.toSet())
        assertEquals(0, told)
    }

    @Test
    fun `an older home server that answers with an empty playlist is asked once more, then the film plays`() = runTest {
        playing()

        fails(Reason.Rejected)
        fails(Reason.Rejected)

        assertEquals(listOf<String?>(SOUND, SOUND, WHOLE), addresses)
        assertEquals(PLACE to 1, controller.lastStartPositionMs to told)
    }

    @Test
    fun `what does not play the sound-only stream has nothing to go on from`() = runTest {
        assertEquals(false, playing(listening = false).playCurrentFromItsWholeFile(PLACE))
        assertEquals(false, playing(film(sound = null)).playCurrentFromItsWholeFile(PLACE))

        assertEquals(listOf<String?>(WHOLE, WHOLE), addresses)
    }

    private fun film(sound: String? = SOUND) = PlayableItem(
        item = MediaItem(
            id = FILM,
            sourceId = SourceId("torrent"),
            title = "a film",
            publishedAt = null,
            duration = null,
            mediaUrl = HttpUrl.of(WHOLE),
        ),
        handle = PlayHandle.Podcast(audioUrl = sound?.let(HttpUrl::of)),
    )

    private companion object {
        val FILM = MediaItemId("torrent:abc:7")
        const val SOUND = "https://home.test/ts/audio/abc/7/index.m3u8"
        const val WHOLE = "https://home.test/ts/stream/film.mkv"
        const val PLACE = 5_220_000L
        const val FAR_MORE_THAN_THE_BUDGET = 40
    }
}
