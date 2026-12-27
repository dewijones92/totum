package com.dewijones92.totum.treat

import com.dewijones92.totum.common.HttpUrl
import com.dewijones92.totum.data.backup.toBackup
import com.dewijones92.totum.data.home.HomeAnswer
import com.dewijones92.totum.data.targets.SleepKind
import com.dewijones92.totum.data.targets.Target
import com.dewijones92.totum.data.targets.TargetEntry
import com.dewijones92.totum.data.targets.TargetKind
import com.dewijones92.totum.data.targets.TargetSleep
import com.dewijones92.totum.data.targets.TargetSleepAsk
import com.dewijones92.totum.data.targets.TargetState
import com.dewijones92.totum.data.targets.TargetTrouble
import com.dewijones92.totum.data.targets.TroubleKind
import com.dewijones92.totum.domain.MediaItem
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.PlayHandle
import com.dewijones92.totum.domain.PlayableItem
import com.dewijones92.totum.domain.SourceId
import com.dewijones92.totum.operations.OperationEnd
import com.dewijones92.totum.operations.OperationKind
import com.dewijones92.totum.operations.Operations
import com.dewijones92.totum.pins.Pin
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

private fun treatItem(id: String) = PlayableItem(
    MediaItem(
        id = MediaItemId(id),
        sourceId = SourceId("s"),
        title = id,
        publishedAt = null,
        duration = null,
        mediaUrl = HttpUrl.of("https://x.test/$id.mp4"),
    ),
    PlayHandle.Podcast(),
)

@Suppress("LargeClass")
@OptIn(ExperimentalCoroutinesApi::class)
class TreatTest {

    private val pin = Pin.Playlist("PL1", "Tin Stork", null, music = false)
    private val lg = Target("lg", "LG TV", TargetKind.TV)

    private fun state(
        canSwitchOff: Boolean = true,
        playing: Boolean = false,
        starting: Boolean = false,
        sleep: TargetSleep? = null,
    ) = TargetState(lg, playing = playing, starting = starting, canSwitchOff = canSwitchOff, sleep = sleep)

    private class Harness(scope: TestScope, canSwitchOff: Boolean, listed: Boolean) {
        val targets = MutableStateFlow(
            if (listed) {
                listOf(TargetState(Target("lg", "LG TV", TargetKind.TV), canSwitchOff = canSwitchOff))
            } else {
                emptyList()
            },
        )
        val played = mutableListOf<Pair<String, TreatContent>>()
        val sentWith = mutableListOf<TargetSleepAsk>()
        val savedWhenSent = mutableListOf<TreatRunning>()
        var savedNow: () -> TreatRunning = { TreatRunning() }
        val looks = ArrayDeque<TreatLook>()
        var looked = 0
        var shownAs: String? = null
        var awaitForever = false
        var contentWaits = false
        var stopAnswer: HomeAnswer<TargetState> = HomeAnswer.Ok(TargetState(Target("lg", "LG TV", TargetKind.TV)))
        val armed = mutableListOf<Pair<String, TargetSleepAsk>>()
        val stopped = mutableListOf<String>()
        val inOrder = mutableListOf<String>()
        val notices = mutableListOf<String>()
        var playAnswer: HomeAnswer<TargetState> = HomeAnswer.Ok(
            TargetState(Target("lg", "LG TV", TargetKind.TV), playing = true, canSwitchOff = canSwitchOff),
        )
        var armAnswer: HomeAnswer<TargetState> = HomeAnswer.Ok(
            TargetState(Target("lg", "LG TV", TargetKind.TV), playing = true, canSwitchOff = canSwitchOff),
        )
        var contentAnswer: TreatContentResult = TreatContentResult.Found(
            TreatContent("Tin Stork", listOf(treatItem("film")), "playlist:PL1", "Tin Stork"),
        )
        val operations = Operations { scope.testScheduler.currentTime }

        val ports = TreatPorts(
            targets = targets,
            fadeSeconds = { 20 },
            content = {
                if (contentWaits) awaitCancellation()
                contentAnswer
            },
            play = { id, content, ask ->
                played += id to content
                inOrder += "play $id"
                sentWith += ask
                savedWhenSent += savedNow()
                playAnswer
            },
            look = {
                looked++
                looks.removeFirstOrNull() ?: TreatLook(answered = false, state = null)
            },
            awaitStarted = {
                if (awaitForever) awaitCancellation()
                targets.value.firstOrNull()
            },
            arm = { id, ask ->
                armed += id to ask
                inOrder += "timer $id"
                armAnswer
            },
            stopNow = { id ->
                stopped += id
                stopAnswer
            },
            subject = { title, tv -> "$title on $tv" },
            detail = { minutes, end -> "$minutes min left, then $end" },
            checking = { "checking" },
            shown = { shownAs ?: it.title },
            notice = object : TreatNotice {
                override fun on(title: String, tv: String, endsAtMs: Long) {
                    notices += "on $title $tv $endsAtMs"
                }

                override fun off(why: String) {
                    notices += "off $why"
                }
            },
        )
    }

    private fun TestScope.harness(canSwitchOff: Boolean = true, listed: Boolean = true) =
        Harness(this, canSwitchOff, listed)

    private fun TestScope.treat(
        h: Harness,
        store: TreatStore = InMemoryTreatStore(
            TreatChoice(pinKey = pin.key, targetId = "lg", targetLabel = "LG TV"),
        ),
    ) = Treat(store, { listOf(pin) }, h.ports, h.operations, backgroundScope, clock = { testScheduler.currentTime })

    private fun TestScope.ticks(ms: Long) {
        advanceTimeBy(ms)
        runCurrent()
    }

    @Test
    fun `a tap with nothing chosen does not touch the home server`() = runTest {
        val h = harness()
        val treat = treat(h, InMemoryTreatStore())

        treat.tap("a test")
        runCurrent()

        assertEquals(TreatStatus.NotSetUp, treat.status.value)
        assertTrue(h.played.isEmpty() && h.armed.isEmpty())
    }

    @Test
    fun `a tap starts the saved defaults at once, and the home server is asked to time it`() = runTest {
        val h = harness()
        val treat = treat(h)

        treat.tap("a test")
        runCurrent()

        assertEquals(listOf("lg"), h.played.map { it.first })
        val (id, ask) = h.armed.single()
        assertEquals("lg", id)
        assertEquals(
            TargetSleepAsk(
                SleepKind.AFTER_TIME,
                seconds = 15 * 60,
                fadeSeconds = 20,
                switchOff = true,
                stop = false,
                treat = true,
            ),
            ask,
        )
        val on = treat.status.value as TreatStatus.On
        assertEquals(15 * 60_000L, on.endsAtMs)
        assertFalse(on.fellBack)
        assertEquals(listOf("on Tin Stork LG TV 900000"), h.notices)
    }

    @Test
    fun `a title the shield hides is hidden in the tile, the strip and the notification, after a restart too`() =
        runTest {
            val h = harness().apply { shownAs = "A match" }
            val store = InMemoryTreatStore(TreatChoice(pinKey = pin.key, targetId = "lg", targetLabel = "LG TV"))
            val treat = treat(h, store)

            treat.tap("a test")
            assertEquals(TreatStatus.Starting("A match", "LG TV"), treat.status.value)
            runCurrent()

            assertEquals("A match", (treat.status.value as TreatStatus.On).title)
            assertEquals("A match on LG TV", h.operations.running.value.single().subject)
            assertEquals(listOf("on A match LG TV 900000"), h.notices)
            assertEquals("the log and the record keep the real one", "Tin Stork", store.readRunning().title)

            val reopened = harness()
            val again = treat(reopened, store)
            again.resume()
            runCurrent()
            assertEquals("A match", (again.status.value as TreatStatus.On).title)
            assertEquals("A match on LG TV", reopened.operations.running.value.single().subject)
        }

    @Test
    fun `a treat with nothing to play does not name the hidden title`() = runTest {
        val h = harness().apply {
            shownAs = "A match"
            contentAnswer = TreatContentResult.Failed("gone")
        }
        val treat = treat(h)

        treat.tap("a test")
        runCurrent()

        assertEquals(TreatStatus.Failed(TreatFailure.NothingToPlay("A match", "gone")), treat.status.value)
    }

    @Test
    fun `a start with other settings for this time leaves the saved defaults alone`() = runTest {
        val h = harness()
        val store = InMemoryTreatStore(TreatChoice(pinKey = pin.key, targetId = "lg", targetLabel = "LG TV"))
        val treat = treat(h, store)

        treat.start("the sheet", override = treat.choice.value.copy(minutes = 30, end = TreatEnd.PAUSE, fade = false))
        runCurrent()

        val ask = h.armed.single().second
        assertEquals(30 * 60, ask.seconds)
        assertEquals(0, ask.fadeSeconds)
        assertFalse(ask.switchOff || ask.stop)
        assertEquals(TreatChoice(pinKey = pin.key, targetId = "lg", targetLabel = "LG TV"), store.read())
        assertEquals(15, treat.choice.value.minutes)
    }

    @Test
    fun `saving defaults changes what the next tap asks for`() = runTest {
        val h = harness()
        val treat = treat(h)

        treat.choose(treat.choice.value.copy(minutes = 45, end = TreatEnd.STOP), "a test")
        treat.tap("a test")
        runCurrent()

        val ask = h.armed.single().second
        assertEquals(45 * 60, ask.seconds)
        assertTrue(ask.stop)
        assertFalse(ask.switchOff)
    }

    @Test
    fun `a TV that cannot be switched off is stopped instead, and the status says so`() = runTest {
        val h = harness(canSwitchOff = false)
        val treat = treat(h)

        treat.tap("a test")
        runCurrent()

        val ask = h.armed.single().second
        assertTrue("stop instead", ask.stop)
        assertFalse("never asks for what it cannot do", ask.switchOff)
        val on = treat.status.value as TreatStatus.On
        assertTrue(on.fellBack)
        assertEquals(TreatEnd.STOP, on.end)
    }

    @Test
    fun `when the timer cannot be set the TV is stopped so nothing is left running with no end`() = runTest {
        val h = harness()
        h.armAnswer = HomeAnswer.No("HTTP 503")
        val store = InMemoryTreatStore(TreatChoice(pinKey = pin.key, targetId = "lg", targetLabel = "LG TV"))
        val treat = treat(h, store)

        treat.tap("a test")
        runCurrent()

        assertEquals(listOf("lg"), h.stopped)
        val failed = treat.status.value as TreatStatus.Failed
        assertTrue(failed.failure is TreatFailure.TimerNotSet)
        assertFalse(store.readRunning().on)
    }

    @Test
    fun `a TV the home server will not play on is left alone, nothing is stopped on it`() = runTest {
        val h = harness()
        h.playAnswer = HomeAnswer.No("busy", 409)
        val treat = treat(h)

        treat.tap("a test")
        runCurrent()

        assertTrue("it never took ours, so it is not ours to stop", h.stopped.isEmpty())
        assertTrue(h.armed.isEmpty())
        assertTrue((treat.status.value as TreatStatus.Failed).failure is TreatFailure.WontTake)
    }

    @Test
    fun `a TV the home server does not list is a failure that names what it did list`() = runTest {
        val h = harness(listed = false)
        val treat = treat(h)

        treat.tap("a test")
        runCurrent()

        val failure = (treat.status.value as TreatStatus.Failed).failure
        assertEquals(TreatFailure.TvNotFound("LG TV", emptyList()), failure)
        assertTrue(h.played.isEmpty())
    }

    @Test
    fun `the strip shows the treat with its time left and stopping it stops the TV and ends the timer`() = runTest {
        val h = harness()
        val treat = treat(h)
        treat.tap("a test")
        runCurrent()
        ticks(6_000)

        val shown = h.operations.running.value.single()
        assertEquals(OperationKind.TREAT, shown.kind)
        assertEquals("Tin Stork on LG TV", shown.subject)
        assertEquals("15 min left, then SWITCH_OFF", shown.detail)

        h.operations.cancel(shown.id)
        runCurrent()

        assertEquals(listOf("lg"), h.stopped)
        assertEquals(TreatStatus.Ready, treat.status.value)
        assertTrue(h.operations.running.value.isEmpty())
    }

    @Test
    fun `stopping from the tile does the same`() = runTest {
        val h = harness()
        val treat = treat(h)
        treat.tap("a test")
        runCurrent()

        treat.tap("a second tap")
        runCurrent()

        assertEquals(listOf("lg"), h.stopped)
        assertEquals(TreatStatus.Ready, treat.status.value)
        assertEquals("off stopped: tapped from a second tap", h.notices.last())
    }

    @Test
    fun `when time is up the treat is over and the home server did the ending`() = runTest {
        val h = harness()
        val store = InMemoryTreatStore(TreatChoice(pinKey = pin.key, targetId = "lg", targetLabel = "LG TV"))
        val treat = treat(h, store)
        treat.tap("a test")
        runCurrent()
        h.targets.value = listOf(state(playing = true, sleep = TargetSleep(SleepKind.AFTER_TIME, remainingMs = 1)))

        ticks(15 * 60_000L + 1_000)

        assertTrue("the phone stopped nothing: the timer on the home server ends it", h.stopped.isEmpty())
        assertEquals(TreatStatus.Ready, treat.status.value)
        assertFalse(store.readRunning().on)
    }

    @Test
    fun `a treat whose timer has vanished from the home server ends early instead of counting down`() =
        runTest {
            val h = harness()
            val treat = treat(h)
            treat.tap("a test")
            runCurrent()
            h.targets.value = listOf(state(playing = false, sleep = null))

            ticks(60_000)

            assertEquals(TreatStatus.Ready, treat.status.value)
            assertTrue(h.operations.running.value.isEmpty())
        }

    @Test
    fun `after the app restarts a treat with time left is watched again, and one that is over is cleared`() = runTest {
        val h = harness()
        val running = TreatRunning("lg", "LG TV", "Tin Stork", endsAtMs = 10 * 60_000L, end = TreatEnd.SWITCH_OFF)
        val store = InMemoryTreatStore(TreatChoice(pinKey = pin.key, targetId = "lg"), running)
        val resumed = treat(h, store)

        resumed.resume()
        runCurrent()

        val on = resumed.status.value as TreatStatus.On
        assertEquals("Tin Stork", on.title)
        assertEquals(10 * 60_000L, on.endsAtMs)
        assertTrue(h.played.isEmpty() && h.armed.isEmpty())
        assertEquals(OperationKind.TREAT, h.operations.running.value.single().kind)

        val late = InMemoryTreatStore(
            TreatChoice(pinKey = pin.key, targetId = "lg"),
            TreatRunning("lg", "LG TV", "Tin Stork", endsAtMs = -1, end = TreatEnd.STOP),
        )
        val over = treat(harness(), late)
        over.resume()
        runCurrent()
        assertFalse(late.readRunning().on)
        assertNull((over.status.value as? TreatStatus.On))
    }

    private val lost = HomeAnswer.No("❌ The home server didn't answer", unreachable = true)

    private fun ours(
        playing: Boolean = true,
        starting: Boolean = false,
        at: Int = 0,
        id: String = "film",
        sleep: TargetSleep? = null,
    ) = TreatLook(
        answered = true,
        state = state(playing = playing, starting = starting, sleep = sleep)
            .copy(entries = listOf(TargetEntry(treatItem(id).toBackup())), at = at),
    )

    private fun timer(leftMs: Long) = TargetSleep(SleepKind.AFTER_TIME, remainingMs = leftMs)

    private fun savedStore() = InMemoryTreatStore(TreatChoice(pinKey = pin.key, targetId = "lg", targetLabel = "LG TV"))

    @Test
    fun `the timer goes with the play and the treat is saved before anything is sent`() = runTest {
        val h = harness()
        val store = savedStore()
        h.savedNow = store::readRunning
        val treat = treat(h, store)

        treat.tap("a test")
        runCurrent()

        assertEquals(h.armed.single().second, h.sentWith.single())
        val saved = h.savedWhenSent.single()
        assertEquals("lg", saved.targetId)
        assertFalse("nothing has confirmed the timer yet", saved.timerSet)
        assertEquals(listOf("film"), saved.itemIds)
        assertEquals(h.sentWith.single(), saved.ask)
        assertTrue("and it is confirmed once the timer is set", store.readRunning().timerSet)
    }

    @Test
    fun `a lost answer to the play is looked up, and a treat that is playing gets its timer`() = runTest {
        val h = harness()
        h.playAnswer = lost
        h.looks += ours()
        val treat = treat(h)

        treat.tap("a test")
        runCurrent()

        assertEquals(15 * 60, h.armed.single().second.seconds)
        assertTrue(treat.status.value is TreatStatus.On)
        assertTrue(h.stopped.isEmpty())
    }

    @Test
    fun `a treat found later, after the home server was out of reach, gets the time that is left`() = runTest {
        val h = harness()
        h.playAnswer = lost
        val store = savedStore()
        val treat = treat(h, store)

        treat.tap("a test")
        runCurrent()
        ticks(10_000)

        assertTrue((treat.status.value as TreatStatus.Failed).failure is TreatFailure.NoClearAnswer)
        assertTrue("kept, so a restart looks for it too", store.readRunning().on)

        h.looks += TreatLook(answered = false, state = null)
        h.looks += ours()
        ticks(60_000)

        val seconds = h.armed.single().second.seconds
        assertTrue("$seconds s", seconds in 13 * 60..14 * 60)
        assertTrue(treat.status.value is TreatStatus.On)
        assertTrue(store.readRunning().timerSet)
    }

    @Test
    fun `a lost answer about a TV that is playing something else ends the looking and stops nothing`() = runTest {
        val h = harness()
        h.playAnswer = lost
        repeat(3) { h.looks += ours(id = "another-film") }
        h.looks += ours(id = "another-film")
        val store = savedStore()
        val treat = treat(h, store)

        treat.tap("a test")
        runCurrent()
        ticks(11_000)

        assertTrue((treat.status.value as TreatStatus.Failed).failure is TreatFailure.WontTake)
        assertFalse(store.readRunning().on)
        assertTrue(h.stopped.isEmpty() && h.armed.isEmpty())
    }

    @Test
    fun `a timer the phone could not set again is no reason to stop when the one sent with the play is held`() =
        runTest {
            val h = harness()
            h.playAnswer = HomeAnswer.Ok(state(playing = true, sleep = timer(14 * 60_000L)))
            h.armAnswer = lost
            val treat = treat(h)

            treat.tap("a test")
            runCurrent()

            assertTrue(h.stopped.isEmpty())
            assertEquals(14 * 60_000L, (treat.status.value as TreatStatus.On).endsAtMs)
        }

    @Test
    fun `a longer timer that was there already is not taken for the treat's own`() = runTest {
        val h = harness()
        h.playAnswer = HomeAnswer.Ok(state(playing = true, sleep = timer(8 * 3_600_000L)))
        h.armAnswer = lost
        val treat = treat(h)

        treat.tap("a test")
        runCurrent()

        assertEquals(listOf("lg"), h.stopped)
    }

    @Test
    fun `when neither the timer nor the stop gets through, the treat is looked for until it has an end`() = runTest {
        val h = harness()
        h.armAnswer = lost
        h.stopAnswer = lost
        val store = savedStore()
        val treat = treat(h, store)

        treat.tap("a test")
        runCurrent()
        assertTrue((treat.status.value as TreatStatus.Failed).failure is TreatFailure.TimerNotSet)
        assertTrue(store.readRunning().on)

        h.armAnswer = HomeAnswer.Ok(state(playing = true))
        h.looks += ours()
        ticks(30_000)

        assertEquals(2, h.armed.size)
        assertTrue(treat.status.value is TreatStatus.On)
    }

    @Test
    fun `a start called off while the home server is out of reach is stopped when it answers again`() = runTest {
        val h = harness()
        h.playAnswer = lost
        val store = savedStore()
        val treat = treat(h, store)
        treat.tap("a test")
        runCurrent()

        h.operations.cancel(h.operations.running.value.single().id)
        runCurrent()
        assertTrue(store.readRunning().stopAsked)

        assertTrue("not known to be ours yet", h.stopped.isEmpty())

        h.looks += ours()
        ticks(30_000)

        assertEquals(listOf("lg"), h.stopped)
        assertTrue(h.armed.isEmpty())
        assertFalse(store.readRunning().on)
    }

    @Test
    fun `a start called off before the TV took it does not stop what somebody else is playing`() = runTest {
        val h = harness()
        h.playAnswer = lost
        repeat(2) { h.looks += ours(id = "another-film") }
        val store = savedStore()
        val treat = treat(h, store)
        treat.tap("a test")
        runCurrent()

        h.operations.cancel(h.operations.running.value.single().id)
        runCurrent()

        assertTrue(h.stopped.isEmpty())
        assertFalse(store.readRunning().on)
        assertEquals(TreatStatus.Ready, treat.status.value)
    }

    @Test
    fun `a start called off once the TV had taken it is stopped, and looked for again if the stop is lost`() = runTest {
        val h = harness()
        h.playAnswer = HomeAnswer.Ok(state(starting = true))
        h.awaitForever = true
        h.stopAnswer = lost
        val store = savedStore()
        val treat = treat(h, store)
        treat.tap("a test")
        runCurrent()

        treat.stop("a test")
        runCurrent()

        assertEquals(listOf("lg"), h.stopped)
        assertTrue(store.readRunning().stopAsked)
    }

    private fun TestScope.lostAndLookedFor(h: Harness, store: TreatStore = savedStore()): Treat {
        h.playAnswer = lost
        val treat = treat(h, store)
        treat.tap("a test")
        runCurrent()
        ticks(10_000)
        return treat
    }

    private fun TestScope.endsOf(h: Harness): List<OperationEnd> {
        val ends = mutableListOf<OperationEnd>()
        backgroundScope.launch { h.operations.ended.collect { ends += it.end } }
        runCurrent()
        return ends
    }

    @Test
    fun `the looking is on the strip, and the same row becomes the treat's when it is found`() = runTest {
        val h = harness()
        val treat = lostAndLookedFor(h)
        val ends = endsOf(h)

        val looking = h.operations.running.value.single()
        assertEquals(OperationKind.TREAT, looking.kind)
        assertEquals("Tin Stork on LG TV", looking.subject)
        assertEquals("checking", looking.detail)

        h.looks += ours()
        ticks(30_000)

        val watching = h.operations.running.value.single()
        assertEquals("one row all along", looking.id, watching.id)
        assertEquals("15 min left, then SWITCH_OFF", watching.detail)
        assertTrue(ends.isEmpty())
        assertTrue(treat.status.value is TreatStatus.On)

        h.operations.cancel(watching.id)
        runCurrent()

        assertEquals(listOf("lg"), h.stopped)
        assertTrue(h.operations.running.value.isEmpty())
    }

    @Test
    fun `stopping the looking from the strip stops the treat once and looks no more`() = runTest {
        val h = harness()
        val store = savedStore()
        val treat = lostAndLookedFor(h, store)
        val before = h.looked
        h.looks += ours()

        h.operations.cancel(h.operations.running.value.single().id)
        runCurrent()
        ticks(120_000)

        assertEquals(listOf("lg"), h.stopped)
        assertEquals(before + 1, h.looked)
        assertTrue(h.armed.isEmpty() && h.operations.running.value.isEmpty())
        assertFalse(store.readRunning().on)
        assertEquals(TreatStatus.Ready, treat.status.value)
    }

    @Test
    fun `stopping the looking while the home server is out of reach tries once and gives up`() = runTest {
        val h = harness()
        val store = savedStore()
        lostAndLookedFor(h, store)
        val before = h.looked

        h.operations.cancel(h.operations.running.value.single().id)
        runCurrent()
        ticks(120_000)

        assertEquals(before + 1, h.looked)
        assertTrue("not known to be ours", h.stopped.isEmpty())
        assertFalse(store.readRunning().on)
        assertTrue(h.operations.running.value.isEmpty())
    }

    @Test
    fun `a new start takes over from the looking without stopping the TV or leaving a second row`() = runTest {
        val h = harness()
        val treat = lostAndLookedFor(h)
        val ends = endsOf(h)
        h.playAnswer = HomeAnswer.Ok(state(playing = true))
        h.looks += ours()

        treat.tap("a second try")
        runCurrent()

        assertEquals(listOf(OperationEnd.Replaced), ends)
        assertEquals("15 min left, then SWITCH_OFF", h.operations.running.value.single().detail)
        assertTrue(h.stopped.isEmpty())
        assertTrue(treat.status.value is TreatStatus.On)
    }

    private val den = Target("den", "Den TV", TargetKind.TV)
    private val onTheDen = TreatChoice(pinKey = pin.key, targetId = "den", targetLabel = "Den TV")

    private fun Harness.alsoListsTheDen() {
        targets.value += TargetState(den, canSwitchOff = true)
    }

    @Test
    fun `a second start stopped before it is sent leaves the first one to be stopped`() = runTest {
        val stops = listOf<(Harness, Treat) -> Unit>(
            { _, treat -> treat.stop("a test") },
            { h, _ -> h.operations.cancel(h.operations.running.value.single().id) },
        )
        stops.forEach { stop ->
            val h = harness()
            val store = savedStore()
            val treat = lostAndLookedFor(h, store)
            h.contentWaits = true
            treat.tap("a second try")
            runCurrent()

            h.looks += ours()
            stop(h, treat)
            runCurrent()

            assertEquals(listOf("lg"), h.stopped)
            assertEquals("the second was never sent", 1, h.played.size)
            assertFalse(store.readRunning().on)
            assertEquals(TreatStatus.Ready, treat.status.value)
        }
    }

    @Test
    fun `a start on another TV first gives the treat still looked for its end`() = runTest {
        val h = harness()
        h.alsoListsTheDen()
        val store = savedStore()
        val treat = lostAndLookedFor(h, store)
        h.playAnswer = HomeAnswer.Ok(TargetState(den, playing = true, canSwitchOff = true))
        h.looks += ours()

        treat.start("a test", onTheDen)
        runCurrent()

        assertEquals(listOf("play lg", "timer lg", "play den", "timer den"), h.inOrder)
        assertEquals("den", store.readRunning().targetId)
        assertTrue(h.stopped.isEmpty())
        assertEquals("Den TV", (treat.status.value as TreatStatus.On).tv)
    }

    @Test
    fun `a start on another TV is not sent while the first treat cannot be given an end`() = runTest {
        val h = harness()
        h.alsoListsTheDen()
        val store = savedStore()
        val treat = lostAndLookedFor(h, store)

        treat.start("a test", onTheDen)
        runCurrent()

        assertEquals(listOf("lg"), h.played.map { it.first })
        val failure = (treat.status.value as TreatStatus.Failed).failure as TreatFailure.NoClearAnswer
        assertEquals("LG TV", failure.tv)
        assertEquals("still looked for", "lg", store.readRunning().targetId)

        h.looks += ours()
        ticks(30_000)
        assertEquals("LG TV", (treat.status.value as TreatStatus.On).tv)
    }

    @Test
    fun `a start straight after a stop that was lost settles the stopped treat first`() = runTest {
        val h = harness()
        h.alsoListsTheDen()
        h.playAnswer = HomeAnswer.Ok(state(starting = true))
        h.awaitForever = true
        h.stopAnswer = lost
        val store = savedStore()
        val treat = treat(h, store)
        treat.tap("a test")
        runCurrent()

        treat.stop("a test")
        treat.start("a test", onTheDen)
        runCurrent()

        assertEquals(listOf("lg"), h.played.map { it.first })
        assertEquals("lg", store.readRunning().targetId)
        assertTrue(store.readRunning().stopAsked)
    }

    private fun failedToStart(trouble: TargetTrouble?, linked: Boolean) =
        ours(playing = false, sleep = timer(14 * 60_000L)).let { look ->
            look.copy(state = look.state?.copy(trouble = trouble, linked = linked))
        }

    @Test
    fun `a treat that could not start has its timer taken off, so it does not switch the TV off later`() = runTest {
        val h = harness()
        h.playAnswer = lost
        repeat(4) { h.looks += failedToStart(TargetTrouble(TroubleKind.NOT_CONNECTED), linked = false) }
        val store = savedStore()
        val treat = treat(h, store)

        treat.tap("a test")
        runCurrent()
        ticks(11_000)

        assertEquals(listOf("lg" to TargetSleepAsk(SleepKind.OFF)), h.armed)
        assertTrue((treat.status.value as TreatStatus.Failed).failure is TreatFailure.WontTake)
        assertFalse(store.readRunning().on)
    }

    @Test
    fun `a timer that could not be taken off is tried again`() = runTest {
        val h = harness()
        h.playAnswer = lost
        h.armAnswer = lost
        repeat(5) { h.looks += failedToStart(TargetTrouble(TroubleKind.COULD_NOT_PLAY, "film"), linked = true) }
        val store = savedStore()
        treat(h, store).tap("a test")
        runCurrent()
        ticks(11_000)
        assertTrue(store.readRunning().on)

        h.armAnswer = HomeAnswer.Ok(state())
        ticks(30_000)

        assertEquals(2, h.armed.size)
        assertFalse(store.readRunning().on)
    }

    @Test
    fun `a treat somebody paused on the TV keeps its timer`() = runTest {
        val skippedOne = TargetTrouble(TroubleKind.COULD_NOT_PLAY, "skipped-before-it")
        listOf(null, skippedOne).forEach { trouble ->
            val h = harness()
            h.playAnswer = lost
            repeat(4) { h.looks += failedToStart(trouble, linked = true) }
            treat(h).tap("a test")
            runCurrent()
            ticks(11_000)

            assertTrue("$trouble", h.armed.isEmpty() && h.stopped.isEmpty())
        }
    }

    private val unsure = TreatRunning(
        "lg",
        "LG TV",
        "Tin Stork",
        endsAtMs = 10 * 60_000L,
        end = TreatEnd.STOP,
        timerSet = false,
        ask = TargetSleepAsk(SleepKind.AFTER_TIME, seconds = 15 * 60, stop = true, treat = true),
        itemIds = listOf("film"),
    )

    @Test
    fun `an app killed before the timer was set finds the treat playing and sets it`() = runTest {
        val h = harness()
        h.looks += ours()
        val store = InMemoryTreatStore(TreatChoice(pinKey = pin.key, targetId = "lg"), unsure)
        val treat = treat(h, store)

        treat.resume()
        runCurrent()

        assertEquals(unsure.ask!!.copy(seconds = 10 * 60), h.armed.single().second)
        assertEquals(10 * 60_000L, (treat.status.value as TreatStatus.On).endsAtMs)
        assertTrue(store.readRunning().timerSet)
    }

    @Test
    fun `an app killed before the timer was set believes the timer the home server already holds`() = runTest {
        val h = harness()
        h.looks += ours(playing = false, starting = true, at = -1, sleep = timer(9 * 60_000L))
        val treat = treat(h, InMemoryTreatStore(TreatChoice(pinKey = pin.key, targetId = "lg"), unsure))

        treat.resume()
        runCurrent()

        assertTrue(h.armed.isEmpty())
        assertEquals(9 * 60_000L, (treat.status.value as TreatStatus.On).endsAtMs)
    }

    @Test
    fun `a treat found still playing after its time with no timer is ended at once`() = runTest {
        val h = harness()
        h.looks += ours()
        val late = InMemoryTreatStore(TreatChoice(pinKey = pin.key, targetId = "lg"), unsure.copy(endsAtMs = -60_000L))

        treat(h, late).resume()
        runCurrent()

        assertEquals(1, h.armed.single().second.seconds)
    }

    @Test
    fun `a treat whose time was over an hour ago is not looked for`() = runTest {
        val h = harness()
        val old = InMemoryTreatStore(
            TreatChoice(pinKey = pin.key, targetId = "lg"),
            unsure.copy(endsAtMs = -61 * 60_000L),
        )

        treat(h, old).resume()
        runCurrent()

        assertEquals(0, h.looked)
        assertFalse(old.readRunning().on)
    }

    @Test
    fun `a running treat saved by an older version still counts as timed`() {
        val old = """{"targetId":"lg","targetLabel":"LG TV","title":"Tin Stork","endsAtMs":42,"end":"STOP"}"""

        assertTrue(TreatCodec.decodeRunning(old).timerSet)
        assertEquals(unsure, TreatCodec.decodeRunning(TreatCodec.encodeRunning(unsure)))
    }
}
