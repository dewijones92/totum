package com.dewijones92.totum.targets

import com.dewijones92.totum.common.HttpUrl
import com.dewijones92.totum.data.backup.toBackup
import com.dewijones92.totum.data.history.fake.InMemoryPlayHistoryStore
import com.dewijones92.totum.data.home.HomeAnswer
import com.dewijones92.totum.data.home.TargetsApi
import com.dewijones92.totum.data.queue.QueueGroup
import com.dewijones92.totum.data.sponsorblock.SkipSegmentSource
import com.dewijones92.totum.data.targets.Begun
import com.dewijones92.totum.data.targets.DevicePlace
import com.dewijones92.totum.data.targets.DevicePlacesAnswer
import com.dewijones92.totum.data.targets.QueueMode
import com.dewijones92.totum.data.targets.Requester
import com.dewijones92.totum.data.targets.Target
import com.dewijones92.totum.data.targets.TargetControl
import com.dewijones92.totum.data.targets.TargetEntry
import com.dewijones92.totum.data.targets.TargetKind
import com.dewijones92.totum.data.targets.TargetPower
import com.dewijones92.totum.data.targets.TargetQueueRequest
import com.dewijones92.totum.data.targets.TargetState
import com.dewijones92.totum.data.targets.TargetsAnswer
import com.dewijones92.totum.domain.MediaItem
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.PlayHandle
import com.dewijones92.totum.domain.PlayState
import com.dewijones92.totum.domain.PlayableItem
import com.dewijones92.totum.domain.SourceId
import com.dewijones92.totum.innertube.history.fake.FakeYouTubeWatchHistory
import com.dewijones92.totum.operations.Ended
import com.dewijones92.totum.operations.OperationEnd
import com.dewijones92.totum.operations.Operations
import com.dewijones92.totum.playback.fake.FakePlaybackController
import com.dewijones92.totum.queue.PlaybackQueue
import com.dewijones92.totum.queue.QueueNotice
import com.dewijones92.totum.queue.ReachedOn
import com.dewijones92.totum.queue.SentTo
import com.dewijones92.totum.targets.wake.WakeAnswer
import com.dewijones92.totum.targets.wake.WakeGate
import com.dewijones92.totum.targets.wake.WakeReason
import com.dewijones92.totum.targets.wake.Wakes
import com.dewijones92.totum.video.VideoPlaybackLauncher
import com.dewijones92.totum.video.VideoResolver
import com.dewijones92.totum.ytdlp.fake.FakeYtDlpEngine
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class SendToTargetTest {

    private val dispatcher = StandardTestDispatcher()
    private val scope = TestScope(dispatcher)
    private val controller = FakePlaybackController()
    private val operations = Operations()
    private val ended = mutableListOf<Ended>()

    private class Pi : TargetsApi {
        var queueAnswer: HomeAnswer<TargetState>? = null
        val queued = mutableListOf<Pair<String, TargetQueueRequest>>()
        var reads = ArrayDeque<TargetState>()
        override suspend fun targets() = HomeAnswer.Ok(TargetsAnswer(listOfNotNull(reads.removeFirstOrNull())))
        override suspend fun queue(id: String, request: TargetQueueRequest): HomeAnswer<TargetState> {
            queued += id to request
            return queueAnswer ?: HomeAnswer.Ok(
                TargetState(Target(id, "LG TV", TargetKind.TV), at = 0, playing = true),
            )
        }
        override suspend fun control(id: String, control: TargetControl) = HomeAnswer.Ok(TargetState(Target(id, id)))
    }

    private val pi = Pi()
    private var book = PlaceBook()
    private val now = 1_700_000_000_000L
    private val rows = RowsInMemory { now }
    private val fromDevices = PlacesFromDevices(
        rows,
        { controller.state.value?.itemId?.value },
        { controller.state.value?.takeIf { it.wantsToPlay }?.itemId?.value },
        keep = { book = it },
        clock = { now },
    )
    private var atHome = true
    private val targets = TargetsRepository(
        pi,
        { Requester("me", "My phone") },
        InMemoryTargetColours(),
        CoroutineScope(dispatcher),
        operations,
        places = fromDevices,
        placesToSend = PlacesToSend(fromDevices, { false }) { emptyMap() },
        wakes = Wakes(WakeGate({ atHome })),
    )
    private val queue = PlaybackQueue(
        controller = controller,
        launcher = VideoPlaybackLauncher(
            VideoResolver(FakeYtDlpEngine(), SkipSegmentSource { emptyList() }),
            controller,
            FakeYouTubeWatchHistory(),
            InMemoryPlayHistoryStore(),
        ),
        scope = CoroutineScope(dispatcher),
    )
    private val send = SendToTarget(targets, queue, controller, operations, CoroutineScope(dispatcher))

    init {
        CoroutineScope(dispatcher).launch { operations.ended.collect { ended += it } }
    }

    private fun episode(id: String) = PlayableItem(
        MediaItem(
            MediaItemId(id),
            SourceId("feed"),
            "Episode $id",
            publishedAt = null,
            duration = null,
            mediaUrl = HttpUrl.of("https://example.com/$id.mp3"),
        ),
        PlayHandle.Podcast(),
    )

    private fun queued() = queue.state.value.entries.map { it.item.item.id.value }

    @Test
    fun `nothing can be sent while nothing from the queue is playing`() = runTest(dispatcher) {
        advanceUntilIdle()

        assertFalse(send.canSend())
        send.send("lg-tv")
        advanceUntilIdle()

        assertTrue(pi.queued.isEmpty())
    }

    private suspend fun TestScope.sentToASleepingTvAndAnswered(answer: WakeAnswer) {
        atHome = false
        val asleep = TargetState(Target("lg-tv", "LG TV", TargetKind.TV), power = TargetPower.ASLEEP)
        pi.reads += listOf(asleep, asleep)
        targets.refresh("test")
        backgroundScope.launch { targets.wakes.gate.question.collect {} }
        queue.playAll(listOf(episode("a"), episode("b")))
        runCurrent()

        send.send("lg-tv")
        runCurrent()
        val asked = checkNotNull(targets.wakes.gate.question.value)
        assertEquals(WakeReason.Plays("Episode a"), asked.reason)
        assertTrue("no strip says it is being sent", operations.running.value.isEmpty())
        targets.wakes.gate.answer(asked, answer)
        runCurrent()

        assertTrue(pi.queued.isEmpty())
        assertEquals(listOf("a", "b"), queued())
        assertTrue("it plays on here", controller.state.value?.wantsToPlay == true)
    }

    @Test
    fun `a device that sleeps is asked about before anything leaves the phone, and a no keeps all of it here`() =
        runTest(dispatcher) {
            sentToASleepingTvAndAnswered(WakeAnswer.CANCEL)

            assertNull(targets.selected.value)
        }

    @Test
    fun `only its queue opens the queue of the device, and everything stays and plays here`() = runTest(dispatcher) {
        sentToASleepingTvAndAnswered(WakeAnswer.ONLY_OPEN)

        assertEquals("lg-tv", targets.selected.value)
    }

    @Test
    fun `what plays and the rest of its group go to the target from the second it was at, and leave the phone`() =
        runTest(dispatcher) {
            queue.playAll(listOf(episode("a"), episode("b"), episode("c")), QueueGroup("g", "Blonk"))
            queue.enqueue(episode("z"))
            advanceUntilIdle()
            controller.seekTo(45_000)

            assertTrue(send.canSend())
            send.send("lg-tv")
            advanceUntilIdle()

            val (id, request) = pi.queued.single()
            assertEquals("lg-tv", id)
            assertEquals(QueueMode.PLAY, request.mode)
            assertEquals(listOf("a", "b", "c"), request.items.map { it.itemId })
            assertEquals("a", request.startItemId)
            assertEquals(45_000L, request.startAtMs)
            assertEquals("Blonk", request.groupTitle)
            assertEquals("me", request.from?.id)
            assertEquals(listOf("z"), queued())
            assertFalse("the phone pauses", controller.state.value?.wantsToPlay == true)
            assertEquals("lg-tv", targets.selected.value)
            assertEquals(OperationEnd.Done(3), ended.single().end)
        }

    @Test
    fun `a film further on is asked about, and it goes from where the phone is after the answer`() =
        runTest(dispatcher) {
            pi.reads += TargetState(Target("far", "A test TV", TargetKind.TV, fromAnywhere = true, soundOnly = true))
            targets.refresh("test")
            targets.soundOnly.isSeen = true
            val watch = PlayHandle.Video(HttpUrl.of("https://example.com/watch/b"))
            val film = PlayableItem(episode("b").item.copy(mediaUrl = null), watch)
            queue.playAll(listOf(episode("a"), film), QueueGroup("g", "Blonk"))
            advanceUntilIdle()
            controller.seekTo(45_000)

            send.send("far")
            advanceUntilIdle()
            val ask = targets.soundOnly.ask.value!!
            assertTrue(pi.queued.isEmpty())
            assertNull("the phone has all of it in its own queue", ask.run)
            controller.seekTo(75_000)
            targets.soundOnly.answer(ask, soundIsEnough = true)
            advanceUntilIdle()

            val request = pi.queued.single().second
            assertEquals(listOf("a", "b"), request.items.map { it.itemId })
            assertEquals(75_000L, request.startAtMs)
        }

    @Test
    fun `the later items go with their places, and the one that plays with where the phone is`() =
        runTest(dispatcher) {
            rows.put("a", PlayState.InProgress(20_000, 3_600_000))
            rows.put("c", PlayState.InProgress(720_000, 3_600_000))
            queue.playAll(listOf(episode("a"), episode("b"), episode("c")), QueueGroup("g", "Blonk"))
            advanceUntilIdle()
            controller.seekTo(45_000)

            send.send("lg-tv")
            advanceUntilIdle()

            assertEquals(mapOf("a" to 45_000L, "c" to 720_000L), pi.queued.single().second.places)
        }

    @Test
    fun `a refusal from the Pi leaves the phone playing with its queue whole`() = runTest(dispatcher) {
        queue.playAll(listOf(episode("a"), episode("b")))
        advanceUntilIdle()
        pi.queueAnswer = HomeAnswer.No("❌ The home server didn't answer")

        send.send("lg-tv")
        advanceUntilIdle()

        assertEquals(listOf("a", "b"), queued())
        assertTrue(controller.state.value?.wantsToPlay == true)
        assertNull(targets.selected.value)
        assertEquals(OperationEnd.Failed("❌ The home server didn't answer"), ended.single().end)
    }

    @Test
    fun `a target that took the queue but did not start keeps the phone playing and says what was wrong`() =
        runTest(dispatcher) {
            queue.playAll(listOf(episode("a")))
            advanceUntilIdle()
            pi.queueAnswer = HomeAnswer.Ok(
                TargetState(
                    Target("lg-tv", "LG TV", TargetKind.TV),
                    entries = listOf(TargetEntry(episode("a").toBackup())),
                    playing = false,
                    problem = "⚠️ Couldn't reach LG TV",
                ),
            )

            send.send("lg-tv")
            advanceUntilIdle()

            assertEquals(listOf("a"), queued())
            assertTrue(controller.state.value?.wantsToPlay == true)
            assertNull(targets.selected.value)
            assertEquals(OperationEnd.Failed("⚠️ Couldn't reach LG TV"), ended.single().end)
        }

    private fun tv(playing: Boolean = false, starting: Boolean = false, problem: String? = null) = TargetState(
        Target("lg-tv", "LG TV", TargetKind.TV),
        at = 0,
        playing = playing,
        starting = starting,
        problem = problem,
    )

    @Test
    fun `a target that is still starting is waited for, and the queue moves once it plays`() = runTest(dispatcher) {
        queue.playAll(listOf(episode("a"), episode("b")), QueueGroup("g", "Blonk"))
        advanceUntilIdle()
        pi.queueAnswer = HomeAnswer.Ok(tv(starting = true))
        pi.reads = ArrayDeque(listOf(tv(starting = true), tv(playing = true)))

        send.send("lg-tv")
        runCurrent()

        assertEquals("nothing moves while it is starting", listOf("a", "b"), queued())
        assertTrue(controller.state.value?.wantsToPlay == true)
        assertTrue(ended.isEmpty())

        advanceUntilIdle()

        assertTrue(queued().isEmpty())
        assertFalse(controller.state.value?.wantsToPlay == true)
        assertEquals("lg-tv", targets.selected.value)
        assertEquals(OperationEnd.Done(2), ended.single().end)
    }

    @Test
    fun `the place noted for a sent item is where the phone paused, not where it was when the Pi took it`() =
        runTest(dispatcher) {
            queue.playAll(listOf(episode("a"), episode("b")), QueueGroup("g", "Blonk"))
            advanceUntilIdle()
            controller.seekTo(45_000)
            pi.queueAnswer = HomeAnswer.Ok(tv(starting = true))
            pi.reads = ArrayDeque(listOf(tv(starting = true), tv(playing = true)))

            send.send("lg-tv")
            runCurrent()
            controller.seekTo(75_000)
            advanceUntilIdle()

            assertEquals(75_000L, book.sentWith["a"]?.positionMs)
            assertEquals("b was never started", NotedPlace(begun = Begun.LATER), book.sentWith["b"])
        }

    private suspend fun TargetsRepository.heardOnTheSpeaker(ms: Long) {
        val hour = 3_600_000L
        val taken = checkNotNull(places)
        rows.put("a", PlayState.InProgress(45_000, hour))
        taken.arrived(DevicePlacesAnswer("e", 0, now))
        taken.sent(taken.asTheyStand(listOf("a")) { Begun.TOLD })
        taken.arrived(DevicePlacesAnswer("e", 1, now, listOf(DevicePlace(1, "a", "🔈 Bar", ms, hour, atMs = now))))
    }

    @Test
    fun `an item paused here that a speaker took further goes on from there on the next device`() =
        runTest(dispatcher) {
            queue.playAll(listOf(episode("a")))
            advanceUntilIdle()
            controller.seekTo(45_000)
            controller.setPlaying(false)
            targets.heardOnTheSpeaker(2_400_000)
            val told = mutableListOf<QueueNotice.CarriedOn>()
            targets.places?.starts?.tell = { told += it }

            send.send("lg-tv")
            advanceUntilIdle()

            assertEquals(2_400_000L, pi.queued.single().second.startAtMs)
            val from = ReachedOn("a", "🔈 Bar", insteadMs = 45_000, playsOn = SentTo("lg-tv", "lg-tv"))
            assertEquals(listOf(QueueNotice.CarriedOn(2_400_000, from)), told)
        }

    @Test
    fun `an item the phone is playing goes to the device from where the phone is`() = runTest(dispatcher) {
        queue.playAll(listOf(episode("a")))
        advanceUntilIdle()
        controller.seekTo(45_000)
        targets.heardOnTheSpeaker(2_400_000)

        send.send("lg-tv")
        advanceUntilIdle()

        assertEquals(45_000L, pi.queued.single().second.startAtMs)
    }

    @Test
    fun `a target that was starting and then failed keeps the phone playing and says what was wrong`() =
        runTest(dispatcher) {
            queue.playAll(listOf(episode("a")))
            advanceUntilIdle()
            pi.queueAnswer = HomeAnswer.Ok(tv(starting = true))
            pi.reads = ArrayDeque(listOf(tv(problem = "📺 LG TV was switched off")))

            send.send("lg-tv")
            advanceUntilIdle()

            assertEquals(listOf("a"), queued())
            assertTrue(controller.state.value?.wantsToPlay == true)
            assertEquals(OperationEnd.Failed("📺 LG TV was switched off"), ended.single().end)
        }

    @Test
    fun `a target that is not running at all is reported as not started`() = runTest(dispatcher) {
        queue.playAll(listOf(episode("a")))
        advanceUntilIdle()
        pi.queueAnswer = HomeAnswer.Ok(TargetState(Target("lg-tv", "LG TV", TargetKind.TV), playing = false))

        send.send("lg-tv")
        advanceUntilIdle()

        assertEquals(OperationEnd.Failed("❌ It did not start"), ended.single().end)
        assertEquals(listOf("a"), queued())
    }
}
