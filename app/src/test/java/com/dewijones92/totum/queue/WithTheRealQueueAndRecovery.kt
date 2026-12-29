package com.dewijones92.totum.queue

import com.dewijones92.totum.common.HttpUrl
import com.dewijones92.totum.data.history.fake.InMemoryPlayHistoryStore
import com.dewijones92.totum.data.network.LinkQuality
import com.dewijones92.totum.data.sponsorblock.SkipSegmentSource
import com.dewijones92.totum.domain.HomeCopy
import com.dewijones92.totum.domain.LocalCopy
import com.dewijones92.totum.domain.MediaItem
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.PlayHandle
import com.dewijones92.totum.domain.PlayableItem
import com.dewijones92.totum.domain.RepeatMode
import com.dewijones92.totum.domain.SourceId
import com.dewijones92.totum.innertube.history.fake.FakeYouTubeWatchHistory
import com.dewijones92.totum.playback.AutoAdvancer
import com.dewijones92.totum.playback.PlaybackProblem
import com.dewijones92.totum.playback.StreamFailure
import com.dewijones92.totum.playback.StreamFailure.Reason
import com.dewijones92.totum.playback.StreamRecovery
import com.dewijones92.totum.playback.TrackKind
import com.dewijones92.totum.playback.fake.FakePlaybackController
import com.dewijones92.totum.settings.PlaybackMode
import com.dewijones92.totum.video.VideoPlaybackLauncher
import com.dewijones92.totum.video.VideoResolver
import com.dewijones92.totum.ytdlp.fake.FakeYtDlpEngine
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import org.junit.Assert.assertEquals

/**
 * The real queue, launcher, recovery and auto-advance, wired as the app wires them. [asked] is every rung that recovery
 * asked, in order, with what it answered.
 */
@OptIn(ExperimentalCoroutinesApi::class)
abstract class WithTheRealQueueAndRecovery {

    protected val controller: FakePlaybackController = FakePlaybackController()
    protected val engine: FakeYtDlpEngine = FakeYtDlpEngine()
    protected val resolver: VideoResolver = VideoResolver(engine, SkipSegmentSource { emptyList() })
    protected val refused: MutableList<RefusedTap> = mutableListOf()
    protected val asked: MutableList<String> = mutableListOf()
    protected val onDisk: MutableMap<String, LocalCopy> = mutableMapOf()
    protected var homeHeight: Int? = 2160
    protected var decodesAtAll: Boolean = true
    private val connected = MutableStateFlow(true)
    protected var offline: Boolean
        get() = !connected.value
        set(value) {
            connected.value = !value
        }
    protected var asksToWait: Boolean = false
    protected var sabrServes: Boolean = false
    protected var autoPlay: Boolean = true
    protected var sleepAfter: String? = null
    protected var repeat: RepeatMode = RepeatMode.OFF
    protected var link: LinkQuality = LinkQuality.GOOD
    protected var movedOn: Int = 0
    private var now = 1_000_000L

    protected fun TestScope.queue(): PlaybackQueue {
        val queue = PlaybackQueue(
            controller = controller,
            launcher = VideoPlaybackLauncher(
                resolver,
                controller,
                FakeYouTubeWatchHistory(),
                InMemoryPlayHistoryStore(),
            ),
            scope = backgroundScope,
            localCopy = { onDisk[it.value] },
            atHome = { item ->
                homeHeight?.takeIf { item.item.id.value == ID }
                    ?.let { HomeCopy(HttpUrl.of(HOME), audioOnly = false, height = it) }
            },
            tallestHere = { 1080 },
            decodesAtAll = { decodesAtAll },
            offline = { offline },
            pictureRule = PictureRule({ PlaybackMode.VIDEO }, playsOn = { controller.playsOn.value }),
            clock = { now },
            youTubeAsksToWait = { asksToWait },
        )
        recoveryOf(queue).start()
        AutoAdvancer(
            events = controller.events,
            advance = { queue.playNextInQueue() },
            whenQueueEmpty = {},
            isEnabled = { autoPlay },
            scope = backgroundScope,
            repeat = { repeat },
            replay = { queue.replayCurrent(positionMs = 0) },
            fromTheTop = { queue.playFromTheTop(reshuffle = false) },
            sleepsAfter = { (it.value == sleepAfter).also { fires -> if (fires) sleepAfter = null } },
            nothingLeftOf = queue.nothingLeftOf,
            isStillPlaying = { queue.nowPlaying.value?.item?.id == it },
        ).start()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { queue.refusedTaps.collect { refused += it } }
        runCurrent()
        return queue
    }

    private fun TestScope.recoveryOf(queue: PlaybackQueue) = StreamRecovery(
        failures = controller.streamFailures,
        replay = { queue.replayCurrent(it) },
        nothingIsLeft = {
            movedOn++
            queue.nothingIsLeftOfTheStream(it)
        },
        playWithoutTheStream = rung("disk", queue::playCurrentWithoutItsStream),
        playItsStream = { at -> queue.playCurrentFromItsStream(at).also { if (it) asked += "its stream: true" } },
        dropUnreadableCopy = { id, _ -> onDisk -= id.value },
        playOneHeightLower = rung("one lower", queue::playCurrentOneHeightLower),
        playOverSabr = rung("SABR") { sabrServes },
        playTheWholeFile = rung("whole file", queue::playCurrentFromItsWholeFile),
        playTallerCopy = { at, beforeTheSound ->
            val name = if (beforeTheSound) "taller copy" else "taller copy, after the sound"
            queue.playCurrentFromTallerCopy(at, beforeTheSound).also { asked += "$name: $it" }
        },
        playsFromHome = queue::playsFromHome,
        playWithoutThePicture = rung("sound", queue::playCurrentWithoutThePicture),
        linkQuality = { link },
        keepingJumps = { id, recovering -> controller.jumps.during(id, "recovery", recovering) },
        startsAt = { id, failedAt -> controller.jumps.of(id)?.toMs ?: failedAt },
        freshStarts = queue.freshStarts,
        playerIsOn = { controller.state.value?.itemId == it },
        forgetResolved = queue::forgetResolved,
        onSabrStalled = {},
        isOnline = { !offline },
        awaitNetwork = { connected.first { it } },
        scope = backgroundScope,
        backoffMs = 0,
    )

    private fun rung(name: String, play: suspend (Long) -> Boolean): suspend (Long) -> Boolean =
        { at -> play(at).also { asked += "$name: $it" } }

    protected fun onItsSite(id: String = ID, withItsSoundAlone: Boolean = true) {
        val all = FakeYtDlpEngine.sampleMetadata(id)
        val offered = if (withItsSoundAlone) all else all.copy(formats = all.formats.filter { it.hasVideo })
        engine.registerMedia(watch(id), offered)
    }

    /** From now on its site gives no stream for it: removed, private, or only for who is signed in. */
    protected fun goneFromItsSite(id: String = ID) {
        engine.forgetMedia(watch(id))
    }

    /** Where the last play came from, and how many there have been. */
    protected fun TestScope.settled(): Pair<String?, Int> {
        advanceUntilIdle()
        runCurrent()
        return (controller.lastLocalPath ?: controller.lastItem?.mediaUrl?.value) to controller.played.size
    }

    protected suspend fun TestScope.fails(
        at: Long = PLACE,
        reason: Reason = Reason.Rejected,
        id: String = ID,
    ): Pair<String?, Int> {
        controller.failStream(StreamFailure(MediaItemId(id), at, reason))
        return settled()
    }

    /** The decoder stops, long enough after the last failure to be one of its own. */
    protected fun TestScope.failsHere(
        problem: PlaybackProblem = CANNOT_SHOW,
        hasSound: Boolean = true,
    ): Pair<String?, Int> {
        later(A_MOMENT)
        controller.failToPlay(problem, hasSound)
        return settled()
    }

    protected fun later(ms: Long) {
        now += ms
    }

    protected suspend fun TestScope.givenUpOnTheStream(
        at: Long = PLACE,
        queue: PlaybackQueue = queue(),
    ): Pair<String?, Int> {
        queue.playNow(video())
        assertEquals(STREAM to 1, settled())
        assertEquals("the stream gets its second chance", STREAM to 2, fails(at))
        return fails(at)
    }

    protected fun video(id: String = ID): PlayableItem = PlayableItem(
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

    protected companion object {
        const val ID: String = "aaaaaaaaaaa"
        const val BEFORE: String = "bbbbbbbbbbb"
        const val AFTER: String = "ccccccccccc"
        const val LAST: String = "ddddddddddd"
        const val HOME: String = "https://home.test/fetch/files/aaaaaaaaaaa"
        const val SOUND: String = "https://cdn.example.com/aaaaaaaaaaa.m4a"
        const val STREAM: String = "https://cdn.example.com/aaaaaaaaaaa.mp4"
        const val PLACE: Long = 600_000L
        const val LATER_PLACE: Long = 660_000L
        const val NEAR_THE_START: Long = 5_000L
        const val A_MOMENT: Long = 2_000L
        val CANNOT_SHOW: PlaybackProblem.CannotDecode =
            PlaybackProblem.CannotDecode(TrackKind.VIDEO, "VP9", "ERROR_CODE_DECODING_FAILED")

        val CANNOT_HEAR: PlaybackProblem.CannotDecode =
            PlaybackProblem.CannotDecode(TrackKind.AUDIO, "AC-4", "NO_SOUND_DECODER")

        fun streamOf(id: String): String = "https://cdn.example.com/$id.mp4"
        fun watch(id: String): HttpUrl = HttpUrl.of("https://www.youtube.com/watch?v=$id")
    }
}
