package com.dewijones92.totum.stats

import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.data.history.fake.InMemoryPlayHistoryStore
import com.dewijones92.totum.data.sponsorblock.SkipSegmentSource
import com.dewijones92.totum.domain.KaraokeIds
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.MediaKind
import com.dewijones92.totum.innertube.history.fake.FakeYouTubeWatchHistory
import com.dewijones92.totum.playback.PlaybackState
import com.dewijones92.totum.playback.fake.FakePlaybackController
import com.dewijones92.totum.queue.PlaybackQueue
import com.dewijones92.totum.video.VideoPlaybackLauncher
import com.dewijones92.totum.video.VideoResolver
import com.dewijones92.totum.ytdlp.fake.FakeYtDlpEngine
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

@OptIn(ExperimentalCoroutinesApi::class)
class ListenRecorderTest {

    @get:Rule
    val folder = TemporaryFolder()

    private val controller = FakePlaybackController()

    private var looks = 0
    private var lateAtLook = 0
    private var lateMs = 0L

    private val said = mutableListOf<String>()
    private val sinkBefore = Diag.sink

    @Before
    fun hearTheLog() {
        Diag.sink = Diag.Sink { _, tag, message, _ -> if (tag == "stats") said += message }
    }

    @After
    fun putTheLogBack() {
        Diag.sink = sinkBefore
    }

    private fun endings() = said.filter { it.startsWith("listen ended") }.map { it.substringBefore(":") }

    private suspend fun StatsLog.listens() = all("a test").filterIsInstance<StatEvent.Listen>()

    private fun state(
        id: String,
        playing: Boolean,
        kind: MediaKind = MediaKind.PODCAST,
        title: String = "title $id",
        realTitle: String? = null,
    ) = PlaybackState(
        itemId = MediaItemId(id),
        title = title,
        realTitle = realTitle,
        artist = "A show",
        artworkUrl = null,
        kind = kind,
        isPlaying = playing,
        positionMs = 0,
        durationMs = 600_000,
        speed = 1f,
    )

    private fun TestScope.recorder(log: StatsLog, work: CoroutineScope): ListenRecorder {
        val queue = PlaybackQueue(
            controller = controller,
            launcher = VideoPlaybackLauncher(
                VideoResolver(FakeYtDlpEngine(), SkipSegmentSource { emptyList() }),
                controller,
                FakeYouTubeWatchHistory(),
                InMemoryPlayHistoryStore(),
            ),
            scope = work,
        )
        return ListenRecorder(
            controller,
            queue,
            log,
            work,
            now = { testScheduler.currentTime },
            ticks = {
                looks++
                if (looks == lateAtLook) lateMs += 3_000
                testScheduler.currentTime + lateMs
            },
        )
    }

    @Test
    fun `time playing is heard, a pause is not, and the play is written when the item changes`() = runTest {
        val work = backgroundScope
        val log = StatsLog(null, work, StandardTestDispatcher(testScheduler))
        recorder(log, work).start()
        runCurrent()

        controller.emitState(state("ep1", playing = true))
        advanceTimeBy(40_000)
        controller.emitState(state("ep1", playing = false))
        advanceTimeBy(60_000)
        controller.emitState(state("ep2", playing = true))
        advanceTimeBy(2_000)

        val listen = log.all("a test").filterIsInstance<StatEvent.Listen>().single()
        assertEquals("ep1", listen.itemId)
        assertEquals(ListenKind.PODCAST, listen.kind)
        assertTrue("heard ${listen.heardMs}", listen.heardMs in 38_000..41_000)
        assertTrue(listen.counts)
    }

    @Test
    fun `a play cut off by the process ending is recovered on the next start`() = runTest {
        val work = CoroutineScope(coroutineContext + SupervisorJob())
        val dir = folder.newFolder("stats")
        val first = StatsLog(dir, work, StandardTestDispatcher(testScheduler))
        recorder(first, work).start()
        runCurrent()
        controller.emitState(state("ep1", playing = true))
        advanceTimeBy(35_000)
        work.cancel()

        val again = backgroundScope
        val second = StatsLog(dir, again, StandardTestDispatcher(testScheduler))
        recorder(second, again).start()
        advanceTimeBy(1_000)

        val recovered = second.all("a test").filterIsInstance<StatEvent.Listen>().single()
        assertEquals("ep1", recovered.itemId)
        assertTrue("heard ${recovered.heardMs}", recovered.heardMs >= 30_000)
    }

    @Test
    fun `the stats keep the real title while the session shows the shielded one`() = runTest {
        val work = backgroundScope
        val log = StatsLog(null, work, StandardTestDispatcher(testScheduler))
        recorder(log, work).start()
        runCurrent()

        controller.emitState(
            state("m1", playing = true, title = "🙈 Title hidden", realTitle = "A beat B in the final")
        )
        advanceTimeBy(40_000)
        controller.emitState(state("m2", playing = true))
        advanceTimeBy(2_000)

        val listen = log.all("a test").filterIsInstance<StatEvent.Listen>().single()
        assertEquals("A beat B in the final", listen.title)
    }

    @Test
    fun `the log does not say which karaoke song was sung, and the stats on this device do`() = runTest {
        val work = backgroundScope
        val log = StatsLog(null, work, StandardTestDispatcher(testScheduler))
        recorder(log, work).start()
        runCurrent()

        controller.emitState(state("karaoke:tin", playing = true, title = "Tin"))
        advanceTimeBy(40_000)
        controller.emitState(state("ep2", playing = true))
        advanceTimeBy(2_000)

        assertEquals("Tin", log.listens().single().title)
        assertTrue("$said", said.any { "listen ended" in it && KaraokeIds.UNNAMED in it })
        assertEquals(emptyList<String>(), said.filter { "Tin" in it })
    }

    @Test
    fun `a pause in the middle of a second costs and adds nothing to the time heard`() = runTest {
        val work = backgroundScope
        val log = StatsLog(null, work, StandardTestDispatcher(testScheduler))
        recorder(log, work).start()
        runCurrent()

        controller.emitState(state("ep1", playing = true))
        advanceTimeBy(40_300)
        controller.emitState(state("ep1", playing = false))
        advanceTimeBy(57_400)
        controller.emitState(state("ep1", playing = true))
        advanceTimeBy(32_300)
        controller.emitState(state("ep2", playing = true))
        advanceTimeBy(2_000)

        assertEquals(listOf("ep1" to 71_000L), log.listens().map { it.itemId to it.heardMs })
    }

    @Test
    fun `a paused play closes when another item takes its place, playing or not`() = runTest {
        val work = backgroundScope
        val log = StatsLog(null, work, StandardTestDispatcher(testScheduler))
        recorder(log, work).start()
        runCurrent()

        controller.emitState(state("ep1", playing = true))
        advanceTimeBy(40_000)
        controller.emitState(state("ep1", playing = false))
        advanceTimeBy(3_600_000)
        controller.emitState(state("ep2", playing = false))
        advanceTimeBy(1_001)

        assertEquals(listOf("ep1" to 38_000L), log.listens().map { it.itemId to it.heardMs })
        assertEquals(listOf("listen ended (the item changed)"), endings())

        advanceTimeBy(3_600_000)
        controller.emitState(state("ep2", playing = true))
        advanceTimeBy(10_000)
        controller.emitState(state("ep3", playing = false))
        advanceTimeBy(1_001)

        assertEquals(listOf("ep1", "ep2"), log.listens().map { it.itemId })
    }

    @Test
    fun `a play that ends while paused closes once, and playing it again is a new play`() = runTest {
        val work = backgroundScope
        val log = StatsLog(null, work, StandardTestDispatcher(testScheduler))
        recorder(log, work).start()
        runCurrent()

        controller.emitState(state("ep1", playing = true))
        advanceTimeBy(40_000)
        controller.emitState(state("ep1", playing = false))
        advanceTimeBy(600_000)
        controller.endCurrent()
        runCurrent()

        assertEquals(listOf("ep1" to 38_000L), log.listens().map { it.itemId to it.heardMs })
        assertEquals(listOf("listen ended (it ended)"), endings())

        advanceTimeBy(600_000)
        controller.emitState(state("ep1", playing = true))
        advanceTimeBy(20_000)
        controller.emitState(state("ep2", playing = false))
        advanceTimeBy(1_001)

        val listens = log.listens()
        assertEquals(listOf("ep1", "ep1"), listens.map { it.itemId })
        assertEquals(2, listens.map { it.playId }.distinct().size)
    }

    @Test
    fun `the app killed during a pause gives back the play as it was last saved`() = runTest {
        val work = CoroutineScope(coroutineContext + SupervisorJob())
        val dir = folder.newFolder("stats")
        val first = StatsLog(dir, work, StandardTestDispatcher(testScheduler))
        recorder(first, work).start()
        runCurrent()
        controller.emitState(state("ep1", playing = true))
        advanceTimeBy(45_000)
        controller.emitState(state("ep1", playing = false))
        advanceTimeBy(3_600_000)
        work.cancel()

        val again = backgroundScope
        val second = StatsLog(dir, again, StandardTestDispatcher(testScheduler))
        recorder(second, again).start()
        advanceTimeBy(3_600_000)

        assertEquals(listOf("ep1" to 30_000L), second.listens().map { it.itemId to it.heardMs })
        assertEquals(1, said.count { it.startsWith("recovered a play cut off") })
    }

    @Test
    fun `a look that comes three seconds late during play still counts them`() = heardWhenLateAt(look = 10)

    @Test
    fun `and so does the look after it`() = heardWhenLateAt(look = 11)

    private fun heardWhenLateAt(look: Int) = runTest {
        val work = backgroundScope
        val log = StatsLog(null, work, StandardTestDispatcher(testScheduler))
        lateAtLook = look
        recorder(log, work).start()
        runCurrent()

        controller.emitState(state("ep1", playing = true))
        advanceTimeBy(40_000)
        controller.emitState(state("ep2", playing = true))
        advanceTimeBy(1_001)

        assertEquals(listOf("ep1" to 41_000L), log.listens().map { it.itemId to it.heardMs })
    }

    @Test
    fun `nothing is looked at while nothing plays, whether paused, ended or never started`() = runTest {
        val work = backgroundScope
        recorder(StatsLog(null, work, StandardTestDispatcher(testScheduler)), work).start()
        advanceTimeBy(5_000)
        assertEquals("never started", 0, looksInAnHour())

        controller.emitState(state("ep1", playing = true))
        advanceTimeBy(40_000)
        controller.emitState(state("ep1", playing = false))
        advanceTimeBy(5_000)
        assertEquals("paused", 0, looksInAnHour())

        controller.endCurrent()
        advanceTimeBy(5_000)
        assertEquals("ended", 0, looksInAnHour())
    }

    private fun TestScope.looksInAnHour(): Int {
        val before = looks
        advanceTimeBy(3_600_000)
        return looks - before
    }
}
