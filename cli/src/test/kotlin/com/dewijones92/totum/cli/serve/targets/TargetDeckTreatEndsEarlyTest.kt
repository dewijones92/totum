package com.dewijones92.totum.cli.serve.targets

import com.dewijones92.totum.cli.serve.power.OffAnswer
import com.dewijones92.totum.data.targets.QueueMode
import com.dewijones92.totum.data.targets.SleepKind
import com.dewijones92.totum.data.targets.Target
import com.dewijones92.totum.data.targets.TargetAction
import com.dewijones92.totum.data.targets.TargetControl
import com.dewijones92.totum.data.targets.TargetKind
import com.dewijones92.totum.data.targets.TargetQueueRequest
import com.dewijones92.totum.data.targets.TargetSleepAsk
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.file.Files

@OptIn(ExperimentalCoroutinesApi::class)
class TargetDeckTreatEndsEarlyTest {

    private val events = mutableListOf<String>()
    private val player = RecordingPlayer()
    private val dir = Files.createTempDirectory("deck-treat-early").toFile()
    private var sink: String? = "tv"
    private var lookUpFails = false
    private val sounds = TargetSounds { item, _ ->
        check(!lookUpFails) { "the look-up blew up" }
        "https://sound/${item.item.id.value}"
    }

    private inner class PowerLink(override val canSwitchOff: Boolean = true) : TargetLink {
        override suspend fun connect(): String? = sink

        override suspend fun release() {
            events += "release"
        }

        override suspend fun switchOff(): OffAnswer {
            events += "switch off"
            return OffAnswer.Off
        }
    }

    private fun TestScope.deck(canSwitchOff: Boolean = true) = TargetDeck(
        Target("lg-tv", "LG TV", TargetKind.TV),
        player,
        PowerLink(canSwitchOff),
        sounds,
        dir.resolve("tv-$canSwitchOff-${events.hashCode()}.json"),
        clock = { testScheduler.currentTime },
        scope = backgroundScope,
    )

    private suspend fun TargetDeck.playing(vararg ids: String) {
        enqueue(TargetQueueRequest(ids.map { podcastItem(it) }, QueueMode.REPLACE))
    }

    private fun after(seconds: Int, switchOff: Boolean = false, stop: Boolean = false, treat: Boolean = true) =
        TargetControl(
            TargetAction.SLEEP,
            sleep = TargetSleepAsk(
                SleepKind.AFTER_TIME,
                seconds,
                fadeSeconds = 0,
                switchOff = switchOff,
                stop = stop,
                treat = treat,
            ),
        )

    @Test
    fun `a film that ends before the timer still switches the TV off`() = runTest {
        val deck = deck()
        deck.playing("film")
        deck.control(after(900, switchOff = true))
        runCurrent()
        events.clear()

        deck.ended(failed = false)

        assertEquals("handed back, then off, once: $events", listOf("release", "switch off"), events)
        assertNull("the timer is spent", deck.state().sleep)
        assertFalse(deck.state().playing)
    }

    @Test
    fun `a film that ends before the timer is stopped and handed back when the end is stop`() = runTest {
        val deck = deck()
        deck.playing("film")
        deck.control(after(900, stop = true))
        runCurrent()
        events.clear()

        deck.ended(failed = false)

        assertEquals(listOf("release"), events)
        assertNull(deck.state().sleep)
        assertFalse(deck.state().linked)
    }

    @Test
    fun `a film that ends before the timer on a TV that cannot be switched off is only stopped`() = runTest {
        val deck = deck(canSwitchOff = false)
        deck.playing("film")
        deck.control(after(900, switchOff = true))
        runCurrent()
        events.clear()

        deck.ended(failed = false)

        assertFalse("never tried a switch off it cannot do: $events", "switch off" in events)
        assertNull(deck.state().sleep)
    }

    @Test
    fun `a sleep timer set by hand keeps ADR 166's behaviour, its film ending does not switch the TV off`() = runTest {
        val deck = deck()
        deck.playing("film")
        deck.control(after(900, switchOff = true, treat = false))
        runCurrent()
        events.clear()

        deck.ended(failed = false)

        assertFalse("a hand-set timer ends with its playback: $events", "switch off" in events)
        assertNull("and goes with it", deck.state().sleep)
    }

    @Test
    fun `the end action waits for the last item, an earlier one ending changes nothing`() = runTest {
        val deck = deck()
        deck.playing("part-one", "part-two")
        deck.control(after(900, switchOff = true))
        runCurrent()
        events.clear()

        deck.ended(failed = false)

        assertTrue("still playing the second part: $events", events.isEmpty())
        assertTrue(deck.state().playing)
        assertEquals(true, deck.state().sleep?.switchesOff)
    }

    @Test
    fun `a timer that comes with the queue is set before anything plays and ends it with no word from the phone`() =
        runTest {
            val deck = deck()
            val ask = after(900, switchOff = true).sleep

            val accepted = deck.accept(
                TargetQueueRequest(listOf(podcastItem("film")), QueueMode.REPLACE, sleep = ask),
            ) as EnqueueResult.Accepted

            assertTrue("not playing yet", accepted.state.starting)
            assertEquals(900_000L, accepted.state.sleep?.remainingMs)

            deck.startPending()
            assertTrue(deck.state().playing)
            assertEquals(SleepKind.AFTER_TIME, deck.state().sleep?.kind)
            events.clear()

            advanceTimeBy(902_000)
            runCurrent()

            assertFalse(deck.state().playing)
            assertTrue("switched off: $events", "switch off" in events)
        }

    private suspend fun TargetDeck.sentWithATimer() = enqueue(
        TargetQueueRequest(listOf(podcastItem("film")), QueueMode.REPLACE, sleep = after(900, switchOff = true).sleep),
    )

    private suspend fun TestScope.theTimerStillEnds(deck: TargetDeck) {
        assertTrue(deck.state().playing)
        assertEquals("the time already gone still counts", 840_000L, deck.state().sleep?.remainingMs)
        events.clear()

        advanceTimeBy(842_000)
        runCurrent()

        assertFalse(deck.state().playing)
        assertTrue("switched off: $events", "switch off" in events)
    }

    @Test
    fun `the timer outlives a start that could not reach the TV and ends the start that did`() = runTest {
        val deck = deck()
        sink = null
        deck.sentWithATimer()
        assertFalse(deck.state().playing)
        advanceTimeBy(60_000)

        sink = "tv"
        deck.control(TargetControl(TargetAction.PLAY))

        theTimerStillEnds(deck)
    }

    @Test
    fun `the timer outlives a start that threw and ends the one that followed`() = runTest {
        val deck = deck()
        lookUpFails = true
        deck.sentWithATimer()
        assertFalse(deck.state().playing)
        advanceTimeBy(60_000)

        lookUpFails = false
        deck.control(TargetControl(TargetAction.PLAY))

        theTimerStillEnds(deck)
    }

    @Test
    fun `the timer outlives the second try after the audio output failed`() = runTest {
        val deck = deck()
        deck.sentWithATimer()
        player.audioOutputFailed = true

        deck.ended(failed = true)
        advanceTimeBy(60_000)

        assertEquals("started twice", 2, player.requests.size)
        theTimerStillEnds(deck)
    }

    private suspend fun TestScope.aPausedTreatStillEnds(pause: suspend (TargetDeck) -> Unit) {
        val deck = deck()
        deck.sentWithATimer()
        advanceTimeBy(60_000)
        player.positionMs = 20_000
        player.playsNow = true
        deck.deviceSays(true)
        events.clear()

        player.playsNow = false
        pause(deck)
        assertFalse(deck.state().playing)
        assertEquals("a pause does not stop the clock", 840_000L, deck.state().sleep?.remainingMs)

        repeat(13) {
            advanceTimeBy(60_000)
            deck.watch()
        }
        advanceTimeBy(59_000)
        assertEquals("only paused until its time", emptyList<String>(), events)
        assertTrue(deck.state().linked)

        advanceTimeBy(3_000)
        runCurrent()

        assertEquals("handed back, then off, once", listOf("release", "switch off"), events)
        assertNull("the timer is spent", deck.state().sleep)
        assertFalse(deck.state().linked)
    }

    @Test
    fun `a treat paused from Totum is still ended by its timer`() = runTest {
        aPausedTreatStillEnds { it.control(TargetControl(TargetAction.PAUSE)) }
    }

    @Test
    fun `a treat paused with the TV's own remote is still ended by its timer`() = runTest {
        aPausedTreatStillEnds { it.deviceSays(false) }
    }

    @Test
    fun `a queue with nothing playable in it sets no timer`() = runTest {
        val deck = deck()

        val answer = deck.accept(
            TargetQueueRequest(emptyList(), QueueMode.REPLACE, sleep = after(900).sleep),
        )

        assertTrue(answer is EnqueueResult.Refused)
        assertNull(deck.state().sleep)
    }
}
