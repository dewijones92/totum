package com.dewijones92.totum.cli.serve.targets

import com.dewijones92.totum.cli.serve.power.OffAnswer
import com.dewijones92.totum.data.targets.QueueMode
import com.dewijones92.totum.data.targets.SleepKind
import com.dewijones92.totum.data.targets.SwitchOffTick
import com.dewijones92.totum.data.targets.Target
import com.dewijones92.totum.data.targets.TargetAction
import com.dewijones92.totum.data.targets.TargetControl
import com.dewijones92.totum.data.targets.TargetKind
import com.dewijones92.totum.data.targets.TargetPower
import com.dewijones92.totum.data.targets.TargetQueueRequest
import com.dewijones92.totum.data.targets.TargetSleepAsk
import com.dewijones92.totum.data.targets.TroubleKind
import com.dewijones92.totum.data.targets.switchOffTick
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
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
class TargetDeckPowerOffTest {

    private val events = mutableListOf<String>()

    private inner class RecordingPlayer : TargetPlayer {
        override fun play(request: PlayRequest) {
            events += "play"
        }
        override fun pause(paused: Boolean) {
            events += if (paused) "pause" else "resume"
        }
        override fun seek(positionMs: Long) = Unit
        override fun volume(percent: Int) {
            events += "volume $percent"
        }
        override val volumePercent: Int? = 40
        override fun stop() {
            events += "stop"
        }
        override val positionMs: Long? = 1_000
        override val durationMs: Long? = 180_000
        override var onEnded: (failed: Boolean) -> Unit = {}
    }

    private inner class PowerLink(
        override val canSwitchOff: Boolean = true,
        var switchOffAnswer: OffAnswer = OffAnswer.Off,
        override val startsApp: Boolean = false,
        override var power: TargetPower? = null,
        override var powerNote: String? = null,
    ) : TargetLink {
        override suspend fun connect(): String? = "tv"

        override suspend fun release() {
            events += "release"
        }

        override suspend fun switchOff(): OffAnswer {
            events += "switch off"
            return switchOffAnswer
        }
    }

    private val dir = Files.createTempDirectory("deck-poweroff").toFile()
    private val sounds = TargetSounds { item, _ -> "https://sound/${item.item.id.value}" }
    private val tv = Target("lg-tv", "LG TV", TargetKind.TV)

    private fun TestScope.deck(link: TargetLink) = TargetDeck(
        tv,
        RecordingPlayer(),
        link,
        sounds,
        dir.resolve("tv-${link.hashCode()}.json"),
        clock = { testScheduler.currentTime },
        scope = backgroundScope,
    )

    private suspend fun TargetDeck.playing(vararg ids: String) {
        enqueue(TargetQueueRequest(ids.map { podcastItem(it) }, QueueMode.REPLACE))
    }

    private val switchOff = TargetControl(TargetAction.SWITCH_OFF)

    @Test
    fun `switching off a playing TV stops it, hands it back and only then switches it off`() = runTest {
        val deck = deck(PowerLink())
        deck.playing("a")
        events.clear()

        val state = deck.control(switchOff)

        assertEquals(listOf("stop", "release", "switch off"), events)
        assertFalse(state.playing)
        assertNull(state.problem)
    }

    @Test
    fun `switching off an idle TV just switches it off`() = runTest {
        val deck = deck(PowerLink())

        deck.control(switchOff)

        assertEquals(listOf("switch off"), events)
    }

    @Test
    fun `a switch off that fails says why, in words the phone shows as they are`() = runTest {
        val deck = deck(PowerLink(switchOffAnswer = OffAnswer.Failed("it has not been paired: run totum webos-pair")))

        val state = deck.control(switchOff)

        assertEquals("❌ LG TV didn't switch off: it has not been paired: run totum webos-pair", state.problem)
        assertEquals(TroubleKind.WONT_WAKE, state.trouble?.kind)
        assertEquals(state.problem, state.trouble?.reason)
    }

    @Test
    fun `a TV that was asked and says nothing is not called off, and the line goes once it is known to sleep`() =
        runTest {
            val link = PowerLink(switchOffAnswer = OffAnswer.Asked, power = TargetPower.ON)
            val deck = deck(link)

            val asked = "⚠️ LG TV was asked to switch off, but it does not say whether it is off"
            assertEquals(asked, deck.control(switchOff).problem)
            assertEquals(asked, deck.state().problem)

            link.power = TargetPower.ASLEEP
            assertNull(deck.state().problem)
        }

    @Test
    fun `a TV switched off while its wake is under way stays off, with nothing said to be wrong`() = runTest {
        val awake = CompletableDeferred<Unit>()
        val link = object : TargetLink {
            override val canSwitchOff = true
            override var power: TargetPower? = TargetPower.WAKING

            override suspend fun connect(): String? {
                awake.await()
                events += "awake"
                return null
            }

            override suspend fun release() = Unit

            override suspend fun switchOff(): OffAnswer {
                awake.await()
                events += "switch off"
                power = TargetPower.ASLEEP
                return OffAnswer.Off
            }
        }
        val deck = deck(link)

        val wake = async { deck.control(TargetControl(TargetAction.WAKE)) }
        runCurrent()
        val off = async { deck.control(switchOff) }
        runCurrent()
        awake.complete(Unit)

        assertNull(off.await().problem)
        assertNull("the wake must not say it failed", wake.await().problem)
        assertEquals("switch off", events.last())
    }

    private class Start(val name: String, val go: suspend TargetDeck.() -> Unit)

    /** Comes on only when it is let. */
    private inner class SlowLink(val offAnswer: OffAnswer) : TargetLink {
        var awake: CompletableDeferred<Unit>? = null

        override val canSwitchOff = true

        override suspend fun connect(): String {
            awake?.await()
            return "tv"
        }

        override suspend fun release() = Unit

        override suspend fun switchOff(): OffAnswer {
            events += "switch off"
            return offAnswer
        }
    }

    @Test
    fun `a TV switched off while it comes on for something does not play it after all`() = runTest {
        val starts = listOf(
            Start("a queue") { playing("c") },
            Start("Play") { control(TargetControl(TargetAction.PLAY)) },
            Start("Next") { control(TargetControl(TargetAction.NEXT)) },
            Start("a tap on an item") { control(TargetControl(TargetAction.JUMP, itemId = "b")) },
        )
        listOf(OffAnswer.Off, OffAnswer.Asked).forEach { answer ->
            starts.forEach { start ->
                val name = start.name
                val link = SlowLink(answer)
                val deck = deck(link)
                deck.playing("a", "b")
                deck.control(TargetControl(TargetAction.STOP))
                events.clear()
                val awake = CompletableDeferred<Unit>().also { link.awake = it }

                val started = async { start.go(deck) }
                runCurrent()
                val said = deck.control(switchOff)
                assertFalse("$name: nothing is starting any more", said.starting)
                awake.complete(Unit)
                started.await()

                assertEquals("$name, answered $answer", listOf("switch off"), events)
                assertFalse(name, deck.state().playing)
                assertEquals("$name: what came of the switch off stays told", said.problem, deck.state().problem)
            }
        }
    }

    @Test
    fun `after a switch off the next play plays`() = runTest {
        val deck = deck(SlowLink(OffAnswer.Asked))
        deck.control(switchOff)

        deck.playing("a")

        assertTrue(deck.state().playing)
    }

    @Test
    fun `a stick says what a start would wake only while it holds no link, and always whose screen it is on`() =
        runTest {
            val deck = deck(object : TargetLink {
                override val alsoWakes = "LG TV"
                override val shownOn = "lg-tv"

                override suspend fun connect() = "x"

                override suspend fun release() = Unit
            })
            assertEquals("LG TV", deck.state().alsoWakes)

            deck.playing("a")
            assertNull("the next item wakes nothing", deck.state().alsoWakes)
            assertEquals("lg-tv", deck.state().shownOn)
            deck.control(TargetControl(TargetAction.PAUSE))
            assertNull(deck.state().alsoWakes)

            deck.control(TargetControl(TargetAction.STOP))
            assertEquals("LG TV", deck.state().alsoWakes)
        }

    @Test
    fun `a target with no way to switch off refuses, touches nothing and says so`() = runTest {
        val deck = deck(PowerLink(canSwitchOff = false))
        deck.playing("a")
        events.clear()

        val state = deck.control(switchOff)

        assertTrue("nothing was stopped or switched: $events", events.isEmpty())
        assertTrue(state.playing)
        assertEquals("❌ LG TV didn't switch off: Totum has no way to switch it off", state.problem)
    }

    @Test
    fun `the state says whether it can be switched off and whether picking it starts an app`() = runTest {
        val kodi = deck(PowerLink(startsApp = true))
        val plain = deck(object : TargetLink {
            override suspend fun connect(): String? = "x"

            override suspend fun release() = Unit
        })

        assertTrue(kodi.state().canSwitchOff)
        assertTrue(kodi.state().startsApp)
        assertFalse(plain.state().canSwitchOff)
        assertFalse(plain.state().startsApp)
    }

    @Test
    fun `what a wake is doing is shown while it wakes and not after`() = runTest {
        val link = PowerLink(power = TargetPower.WAKING, powerNote = "🔌 Starting Kodi on the Fire Stick…")
        val deck = deck(link)

        assertEquals("🔌 Starting Kodi on the Fire Stick…", deck.state().powerNote)

        link.power = TargetPower.ON
        assertNull(deck.state().powerNote)
    }

    @Test
    fun `the power flags are not saved with the queue`() = runTest {
        val link = PowerLink(startsApp = true)
        val deck = deck(link)
        deck.playing("a")
        val saved = dir.listFiles().orEmpty().first { it.name.startsWith("tv-${link.hashCode()}") }.readText()

        assertFalse(saved.contains("\"canSwitchOff\":true"))
        assertFalse(saved.contains("\"startsApp\":true"))
    }

    private fun after(seconds: Int, switchOff: Boolean) = TargetControl(
        TargetAction.SLEEP,
        sleep = TargetSleepAsk(SleepKind.AFTER_TIME, seconds, fadeSeconds = 10, switchOff = switchOff),
    )

    private suspend fun TestScope.moveTo(ms: Long) {
        advanceTimeBy(ms - testScheduler.currentTime)
        runCurrent()
    }

    @Test
    fun `a sleep timer set to switch off pauses, puts the volume back, then stops and switches the TV off`() = runTest {
        val deck = deck(PowerLink())
        deck.playing("a")
        deck.control(after(30, switchOff = true))
        runCurrent()
        events.clear()

        moveTo(40_000)

        assertEquals("pause", events.first { it == "pause" })
        val pauseAt = events.indexOf("pause")
        val restoreAt = events.indexOf("volume 40")
        val stopAt = events.indexOf("stop")
        val offAt = events.indexOf("switch off")
        assertTrue("paused, then volume back, then stopped, then off: $events", pauseAt < restoreAt)
        assertTrue("the volume was restored before the TV was stopped: $events", restoreAt < stopAt)
        assertTrue(
            "the TV was switched off last: $events",
            stopAt < offAt && offAt == events.lastIndex - 0 ||
                events.indexOf("release") < offAt
        )
        assertEquals(1, events.count { it == "switch off" })
    }

    @Test
    fun `a sleep timer is off by default, so without the option the TV is paused and left on`() = runTest {
        val deck = deck(PowerLink())
        deck.playing("a")
        deck.control(after(30, switchOff = false))
        runCurrent()
        events.clear()

        moveTo(40_000)

        assertTrue("paused: $events", "pause" in events)
        assertFalse("never switched off: $events", "switch off" in events)
        assertFalse("never stopped: $events", "stop" in events)
    }

    @Test
    fun `the state of an armed timer says it will switch off`() = runTest {
        val deck = deck(PowerLink())
        deck.playing("a")

        deck.control(after(30, switchOff = true))

        assertTrue(deck.state().sleep?.switchesOff == true)
        deck.control(after(30, switchOff = false))
        assertFalse(deck.state().sleep?.switchesOff == true)
    }

    private fun onlySwitchOff(switchOff: Boolean, ask: TargetSleepAsk = TargetSleepAsk(SleepKind.AFTER_TIME, 999)) =
        TargetControl(TargetAction.SLEEP, sleep = ask.copy(switchOff = switchOff, onlySwitchOff = true))

    @Test
    fun `ticking switch off during a countdown keeps the countdown and switches the TV off when it ends`() = runTest {
        val deck = deck(PowerLink())
        deck.playing("a")
        deck.control(after(30, switchOff = false))
        runCurrent()
        moveTo(10_000)

        deck.control(onlySwitchOff(true))

        assertTrue(deck.state().sleep?.switchesOff == true)
        assertEquals("the countdown kept its deadline", 20_000L, deck.state().sleep?.remainingMs)
        events.clear()
        moveTo(40_000)
        assertEquals("switched off once, at the original deadline: $events", 1, events.count { it == "switch off" })
    }

    @Test
    fun `unticking switch off during a countdown leaves the TV on when it ends`() = runTest {
        val deck = deck(PowerLink())
        deck.playing("a")
        deck.control(after(30, switchOff = true))
        runCurrent()

        deck.control(onlySwitchOff(false))
        events.clear()
        moveTo(40_000)

        assertTrue("paused: $events", "pause" in events)
        assertFalse("never switched off: $events", "switch off" in events)
    }

    @Test
    fun `a switch off update with no timer armed arms nothing`() = runTest {
        val deck = deck(PowerLink())
        deck.playing("a")

        deck.control(onlySwitchOff(true))

        assertNull(deck.state().sleep)
    }

    @Test
    fun `a switch off update to an after-items timer keeps its items, whatever ids it carries`() = runTest {
        val deck = deck(PowerLink())
        deck.playing("a", "b")
        deck.control(
            TargetControl(
                TargetAction.SLEEP,
                sleep = TargetSleepAsk(SleepKind.AFTER_ITEMS, fadeSeconds = 0, itemIds = listOf("a")),
            ),
        )

        deck.control(onlySwitchOff(true, TargetSleepAsk(SleepKind.AFTER_ITEMS, itemIds = listOf("not-playing"))))
        events.clear()
        deck.ended(failed = false)

        assertEquals("switched off when its item ended: $events", 1, events.count { it == "switch off" })
    }

    @Test
    fun `a Pi too old to know the update re-arms the same countdown from what the phone sends`() = runTest {
        val deck = deck(PowerLink())
        deck.playing("a")
        deck.control(after(30, switchOff = false))
        runCurrent()
        moveTo(10_000)
        val update = switchOffTick(deck.state(), switchOff = true) as SwitchOffTick.UpdateTimer

        deck.control(TargetControl(TargetAction.SLEEP, sleep = update.ask.copy(onlySwitchOff = false)))
        runCurrent()

        assertTrue(deck.state().sleep?.switchesOff == true)
        assertEquals(20_000L, deck.state().sleep?.remainingMs)
        assertEquals(SleepKind.AFTER_TIME, deck.state().sleep?.kind)
    }

    @Test
    fun `a sleep timer after the last item switches the TV off once that item ends`() = runTest {
        val deck = deck(PowerLink())
        deck.playing("a", "b")
        deck.control(
            TargetControl(
                TargetAction.SLEEP,
                sleep = TargetSleepAsk(SleepKind.AFTER_ITEMS, fadeSeconds = 0, itemIds = listOf("a"), switchOff = true),
            ),
        )
        events.clear()

        deck.ended(failed = false)

        assertTrue("stopped, handed back, then off: $events", events.indexOf("stop") < events.indexOf("switch off"))
        assertEquals(1, events.count { it == "switch off" })
    }

    @Test
    fun `a timer that wants a switch off on a TV that cannot be switched off still stops it`() =
        runTest {
            val deck = deck(PowerLink(canSwitchOff = false))
            deck.playing("a")
            deck.control(after(30, switchOff = true))
            runCurrent()
            events.clear()

            moveTo(40_000)

            assertTrue("paused: $events", "pause" in events)
            assertFalse("no switch off was tried: $events", "switch off" in events)
        }
}
