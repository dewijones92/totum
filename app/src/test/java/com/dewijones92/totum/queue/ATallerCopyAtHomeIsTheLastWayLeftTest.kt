package com.dewijones92.totum.queue

import com.dewijones92.totum.common.HttpUrl
import com.dewijones92.totum.data.history.fake.InMemoryPlayHistoryStore
import com.dewijones92.totum.data.network.LinkQuality
import com.dewijones92.totum.data.sponsorblock.SkipSegmentSource
import com.dewijones92.totum.domain.HomeCopy
import com.dewijones92.totum.domain.MediaItem
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.PlayHandle
import com.dewijones92.totum.domain.PlayableItem
import com.dewijones92.totum.domain.PlayedFrom
import com.dewijones92.totum.domain.Refusal
import com.dewijones92.totum.domain.SourceId
import com.dewijones92.totum.innertube.history.fake.FakeYouTubeWatchHistory
import com.dewijones92.totum.playback.AutoAdvancer
import com.dewijones92.totum.playback.PlaybackProblem
import com.dewijones92.totum.playback.StreamFailure
import com.dewijones92.totum.playback.StreamFailure.Reason
import com.dewijones92.totum.playback.StreamRecovery
import com.dewijones92.totum.playback.TrackKind
import com.dewijones92.totum.playback.fake.FakePlaybackController
import com.dewijones92.totum.video.VideoPlaybackLauncher
import com.dewijones92.totum.video.VideoResolver
import com.dewijones92.totum.ytdlp.fake.FakeYtDlpEngine
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The real queue and the real recovery together, for a video whose copy at home is taller than this device decodes
 * well. [asked] is every rung that recovery asked, in order, with what it answered.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class ATallerCopyAtHomeIsTheLastWayLeftTest {

    private val controller = FakePlaybackController()
    private val engine = FakeYtDlpEngine()
    private val refused = mutableListOf<RefusedTap>()
    private val asked = mutableListOf<String>()
    private var homeHeight = 2160
    private var decodesAtAll = true
    private var offline = false
    private var sabrServes = false
    private var link = LinkQuality.GOOD
    private var movedOn = 0

    private fun TestScope.queue(): PlaybackQueue {
        val queue = PlaybackQueue(
            controller = controller,
            launcher = VideoPlaybackLauncher(
                VideoResolver(engine, SkipSegmentSource { emptyList() }),
                controller,
                FakeYouTubeWatchHistory(),
                InMemoryPlayHistoryStore(),
            ),
            scope = backgroundScope,
            atHome = { item ->
                HomeCopy(HttpUrl.of(HOME), audioOnly = false, height = homeHeight).takeIf { item.item.id.value == ID }
            },
            tallestHere = { 1080 },
            decodesAtAll = { decodesAtAll },
            offline = { offline },
        )
        recoveryOf(queue).start()
        AutoAdvancer(
            events = controller.events,
            advance = { queue.playNextInQueue() },
            whenQueueEmpty = {},
            isEnabled = { true },
            scope = backgroundScope,
        ).start()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { queue.refusedTaps.collect { refused += it } }
        runCurrent()
        return queue
    }

    private fun TestScope.recoveryOf(queue: PlaybackQueue) = StreamRecovery(
        failures = controller.streamFailures,
        replay = { queue.replayCurrent(it) },
        moveOn = {
            movedOn++
            true
        },
        playWithoutTheStream = rung("disk", queue::playCurrentWithoutItsStream),
        playOneHeightLower = rung("one lower", queue::playCurrentOneHeightLower),
        playOverSabr = rung("SABR") { sabrServes },
        playTheWholeFile = rung("whole file", queue::playCurrentFromItsWholeFile),
        playTallerCopy = { at, withPicture ->
            val name = if (withPicture) "taller copy" else "taller copy's sound"
            queue.playCurrentFromTallerCopy(at, withPicture).also { asked += "$name: $it" }
        },
        playWithoutThePicture = rung("sound", queue::playCurrentWithoutThePicture),
        linkQuality = { link },
        freshStarts = queue.freshStarts,
        forgetResolved = queue::forgetResolved,
        onSabrStalled = {},
        awaitNetwork = {},
        scope = backgroundScope,
        backoffMs = 0,
    )

    private fun rung(name: String, play: suspend (Long) -> Boolean): suspend (Long) -> Boolean =
        { at -> play(at).also { asked += "$name: $it" } }

    private fun onItsSite(id: String = ID, withItsSoundAlone: Boolean = true) {
        val all = FakeYtDlpEngine.sampleMetadata(id)
        val offered = if (withItsSoundAlone) all else all.copy(formats = all.formats.filter { it.hasVideo })
        engine.registerMedia(watch(id), offered)
    }

    /** Where the last play came from, and how many there have been. */
    private fun TestScope.settled(): Pair<String?, Int> {
        advanceUntilIdle()
        runCurrent()
        return controller.lastItem?.mediaUrl?.value to controller.played.size
    }

    private suspend fun TestScope.fails(at: Long = PLACE): Pair<String?, Int> {
        controller.failStream(StreamFailure(MediaItemId(ID), at, Reason.Rejected))
        return settled()
    }

    private suspend fun TestScope.givenUpOnTheStream(at: Long = PLACE): Pair<String?, Int> {
        queue().playNow(video())
        assertEquals(STREAM to 1, settled())
        assertEquals("the stream gets its second chance", STREAM to 2, fails(at))
        return fails(at)
    }

    private fun assertItsSoundPlaysAndThatIsSaid(times: Int) {
        assertEquals("the picture is off", true, controller.lastAudioOnly)
        assertEquals(List(times) { 2160 }, refused.map { it.soundOfHeight })
        assertTrue("a TV can be offered", refused.all { it.problem?.isPicture == true && it.item != null })
    }

    @Test
    fun `a video that has no stream any more plays from the copy at home, though it is taller than the limit here`() =
        runTest {
            val queue = queue()

            assertTrue(queue.playNow(video()))

            assertEquals(HOME to 1, settled())
            assertEquals("with its picture", false, controller.lastAudioOnly)
            assertEquals(MediaItemId(ID) to PlayedFrom.PI, queue.playedFrom.value)
            assertEquals("nobody is told that it would not", emptyList<RefusedTap>(), refused)
        }

    @Test
    fun `gone from its site and not to be shown here, the copy at home plays as sound, and that is said`() = runTest {
        decodesAtAll = false

        assertTrue(queue().playNow(video()))

        assertEquals(HOME to 1, settled())
        assertItsSoundPlaysAndThatIsSaid(times = 1)
    }

    @Test
    fun `a decoder that fails on the copy at home leaves its sound, at the same place, once`() = runTest {
        queue().playNow(video())
        assertEquals(HOME to 1, settled())
        controller.seekTo(PLACE)

        controller.failToPlay(CANNOT_SHOW)

        assertEquals(HOME to 2, settled())
        assertEquals(PLACE, controller.lastStartPositionMs)
        assertItsSoundPlaysAndThatIsSaid(times = 1)

        controller.failToPlay(CANNOT_SHOW)
        assertEquals("it does not go round", HOME to 2, settled())
    }

    @Test
    fun `by auto-play too the queue goes on, with the sound of a copy it cannot show`() = runTest {
        decodesAtAll = false
        goesThroughTheQueue {}
    }

    @Test
    fun `by auto-play too the queue goes on, when only the decoder knows that it cannot show the copy`() = runTest {
        goesThroughTheQueue {
            assertEquals("with its picture first", false, controller.lastAudioOnly)
            controller.failToPlay(CANNOT_SHOW)
            settled()
        }
    }

    private suspend fun TestScope.goesThroughTheQueue(untilItsSoundPlays: TestScope.() -> Unit) {
        onItsSite(BEFORE)
        onItsSite(AFTER)
        queue().playAll(listOf(video(BEFORE), video(), video(AFTER)))
        assertEquals(streamOf(BEFORE), settled().first)

        controller.endCurrent()
        assertEquals(HOME, settled().first)
        untilItsSoundPlays()
        assertItsSoundPlaysAndThatIsSaid(times = 1)

        controller.endCurrent()
        assertEquals(streamOf(AFTER), settled().first)
    }

    @Test
    fun `near the start SABR goes before the taller copy`() = runTest {
        onItsSite()
        sabrServes = true

        givenUpOnTheStream(NEAR_THE_START)

        assertEquals(listOf("disk: false", "SABR: true"), asked)
    }

    @Test
    fun `a copy this device can show comes after every other picture and before the sound alone`() = runTest {
        onItsSite()
        link = LinkQuality.WEAK

        assertEquals(HOME to 3, givenUpOnTheStream(NEAR_THE_START))

        assertEquals(
            listOf("disk: false", "one lower: false", "SABR: false", "whole file: false", "taller copy: true"),
            asked,
        )
        assertEquals(NEAR_THE_START, controller.lastStartPositionMs)
        assertEquals(false, controller.lastAudioOnly)
    }

    @Test
    fun `it is given up on in its turn, and does not come back`() = runTest {
        onItsSite()
        assertEquals(HOME to 3, givenUpOnTheStream())

        assertEquals("one fault does not end it", HOME to 4, fails())
        asked.clear()
        assertEquals("it was tried", HOME to 4, fails())

        assertEquals(
            listOf("disk: false", "whole file: false") +
                listOf("taller copy: false", "sound: false", "taller copy's sound: false"),
            asked,
        )
        assertEquals(1, movedOn)
    }

    @Test
    fun `a copy this device cannot show comes after the stream's own sound`() = runTest {
        onItsSite()
        decodesAtAll = false

        assertEquals(SOUND to 3, givenUpOnTheStream())

        assertEquals(
            listOf("disk: false", "whole file: false", "taller copy: false", "sound: true"),
            asked,
        )
    }

    @Test
    fun `with no sound of its own in the stream, the sound of a copy it cannot show is the last way`() = runTest {
        onItsSite(withItsSoundAlone = false)
        decodesAtAll = false

        assertEquals(HOME to 3, givenUpOnTheStream())

        assertEquals(
            listOf("disk: false", "whole file: false") +
                listOf("taller copy: false", "sound: false", "taller copy's sound: true"),
            asked,
        )
        assertEquals(PLACE, controller.lastStartPositionMs)
        assertItsSoundPlaysAndThatIsSaid(times = 1)

        assertEquals(HOME to 4, fails())
        assertEquals("then the queue moves on", HOME to 4, fails())
        assertEquals(1, movedOn)
    }

    @Test
    fun `when rescues that start and fail are used up, a copy that was not tried still is, once`() = runTest {
        onItsSite()
        sabrServes = true
        givenUpOnTheStream(NEAR_THE_START)
        repeat(3) { fails(NEAR_THE_START) }
        assertEquals(2, asked.count { it == "SABR: true" })
        asked.clear()

        assertEquals(HOME to 5, fails(NEAR_THE_START))

        assertEquals(listOf("disk: false", "taller copy: true"), asked)
    }

    @Test
    fun `one that fits this device was the first choice, so it does not come back`() = runTest {
        homeHeight = 1080
        queue().playNow(video())
        assertEquals(HOME to 1, settled())

        assertEquals(HOME to 2, fails())
        assertEquals(HOME to 2, fails())
        assertEquals(1, movedOn)
    }

    @Test
    fun `playing it again asks for the stream first`() = runTest {
        val queue = queue()
        queue.playNow(video())
        assertEquals(HOME to 1, settled())
        onItsSite()

        queue.playAt(0, reason = null)

        assertEquals(STREAM to 2, settled())
    }

    @Test
    fun `with no network it is refused for that reason`() = runTest {
        offline = true

        queue().playNow(video())

        assertEquals(null to 0, settled())
        assertEquals(listOf<Refusal?>(Refusal.NotOnThisDevice), refused.map { it.reason })
    }

    private fun video(id: String = ID) = PlayableItem(
        item = MediaItem(
            id = MediaItemId(id),
            sourceId = SourceId("youtube"),
            title = "a video",
            publishedAt = null,
            duration = null,
            mediaUrl = watch(id),
        ),
        handle = PlayHandle.Video(watch(id)),
    )

    private companion object {
        const val ID = "aaaaaaaaaaa"
        const val BEFORE = "bbbbbbbbbbb"
        const val AFTER = "ccccccccccc"
        const val HOME = "https://home.test/fetch/files/aaaaaaaaaaa"
        const val SOUND = "https://cdn.example.com/aaaaaaaaaaa.m4a"
        val STREAM = streamOf(ID)
        const val PLACE = 600_000L
        const val NEAR_THE_START = 5_000L
        val CANNOT_SHOW = PlaybackProblem.CannotDecode(TrackKind.VIDEO, "VP9", "ERROR_CODE_DECODING_FAILED")

        fun streamOf(id: String) = "https://cdn.example.com/$id.mp4"
        fun watch(id: String) = HttpUrl.of("https://www.youtube.com/watch?v=$id")
    }
}
