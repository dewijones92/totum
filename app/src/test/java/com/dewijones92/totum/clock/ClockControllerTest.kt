package com.dewijones92.totum.clock

import com.dewijones92.totum.ui.common.Padlock
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class ClockControllerTest {
    private val ports = FakeClockPorts()
    private val store = InMemoryClockStore()
    private val padlock = Padlock("test", kept = false) {}
    private var made = 0
    private val clock = controller()

    private fun controller() = ClockController(store, ports, padlock) { "t${++made}" }

    private fun start(minutes: Int) = requireNotNull(clock.start(Face("Eggs"), minutes * MINUTE, "test"))

    private fun look() = clock.tell(ClockEvent.Look, "test")

    @Test
    fun `the next look is when the soonest timer ends, and there is none without a timer`() {
        start(20)
        val short = start(5)
        assertEquals(ports.elapsedMs + 5 * MINUTE, ports.lookAt)
        clock.tell(ClockEvent.Timer(short, TimerAsk.Pause), "test")
        assertEquals(ports.elapsedMs + 20 * MINUTE, ports.lookAt)
        clock.view.value.timers.forEach { clock.tell(ClockEvent.Remove(it.id), "test") }
        assertNull(ports.lookAt)
    }

    @Test
    fun `an end sounds once, and stays on the screen when the sound is over`() {
        val id = start(1)
        ports.later(MINUTE)
        look()
        look()
        assertEquals(listOf("sound"), ports.heard)
        assertEquals(setOf(id), clock.sounding.value)
        assertEquals(setOf(id), ports.scene?.sounding)
        clock.quietAll("the time chosen for the sound is over")
        assertEquals(listOf("sound", "hush"), ports.heard)
        assertTrue(clock.sounding.value.isEmpty())
        assertTrue(clock.view.value.timer(id)?.ended == true)
        assertEquals(emptySet<String>(), ports.scene?.sounding)
    }

    @Test
    fun `two timers that end together are both sounding, and hushing one leaves the sound for the other`() {
        val first = start(1)
        val second = start(1)
        ports.later(MINUTE)
        look()
        assertEquals(listOf("sound"), ports.heard)
        assertEquals(setOf(first, second), clock.sounding.value)
        clock.tell(ClockEvent.Remove(first), "test")
        assertEquals(listOf("sound"), ports.heard)
        clock.tell(ClockEvent.Timer(second, TimerAsk.Add()), "test")
        assertEquals(listOf("sound", "hush"), ports.heard)
    }

    @Test
    fun `a sound that Android refuses is not taken for one that sounds`() {
        ports.soundIsAllowed = false
        val id = start(1)
        ports.later(MINUTE)
        look()
        assertTrue(clock.sounding.value.isEmpty())
        assertEquals(emptySet<String>(), ports.scene?.sounding)
        assertTrue(clock.view.value.timer(id)?.ended == true)
    }

    @Test
    fun `with the padlock on nothing changes, and the end still comes and sounds`() {
        val id = start(1)
        padlock.set(true, "test")
        val before = clock.view.value
        listOf(
            ClockEvent.Timer(id, TimerAsk.Pause),
            ClockEvent.Timer(id, TimerAsk.Add()),
            ClockEvent.Remove(id),
            ClockEvent.OnStopwatch(StopwatchAsk.START),
            ClockEvent.DeleteReady(ReadyTimer.MEAL_ID),
            ClockEvent.Choose(ClockChoices(dim = true)),
        ).forEach { assertTrue("$it", clock.tell(it, "test").refused) }
        assertNull(clock.start(Face(), MINUTE, "test"))
        assertEquals(before, clock.view.value)
        ports.later(MINUTE)
        look()
        assertEquals(setOf(id), clock.sounding.value)
    }

    @Test
    fun `opening the padlock stops the sound and brings the buttons of the notifications back`() =
        runTest(UnconfinedTestDispatcher()) {
            clock.followsItsPadlock(backgroundScope)
            start(1)
            padlock.set(true, "test")
            assertTrue(ports.scene?.locked == true)
            ports.later(MINUTE)
            look()
            padlock.set(false, "a 3-second hold")
            assertTrue(clock.sounding.value.isEmpty())
            assertEquals("hush", ports.heard.last())
            assertFalse(ports.scene?.locked == true)
        }

    @Test
    fun `timers live on when the app's process does not`() {
        val id = start(20)
        ports.later(MINUTE)
        val next = controller()
        assertEquals(19 * MINUTE, next.view.value.timer(id)?.leftMs(ports.now()))
        next.tell(ClockEvent.Look, "startup")
        assertEquals(ports.elapsedMs + 19 * MINUTE, ports.lookAt)
    }

    @Test
    fun `a report says how a timer ended and never what it is called`() {
        val id = start(1)
        ports.later(MINUTE + 40)
        look()
        val report = clock.diagnostics
        val end = report.getValue("clock.lastEnd")
        assertTrue(end, end.startsWith("$id ON_TIME, noticed 40ms"))
        assertTrue(report.getValue("clock.timers").contains("$id Ended"))
        assertFalse(report.values.any { "Eggs" in it })
    }

    @Test
    fun `a timer of mine gets a key of its own`() {
        val mine = clock.keepNewReady(Face("Tea", "☕"), 3 * MINUTE, "test")
        assertNotNull(mine)
        assertEquals(mine, clock.view.value.readyTimer(mine!!.id))
        assertNull(clock.keepNewReady(Face("Nothing"), 0, "test"))
    }

    @Test
    fun `a pause that ends by itself gets the next look, goes on under the padlock and is heard softly`() {
        val id = start(20)
        clock.tell(ClockEvent.Timer(id, TimerAsk.PauseFor(2 * MINUTE)), "test")
        assertEquals(ports.elapsedMs + 2 * MINUTE, ports.lookAt)
        padlock.set(true, "test")
        ports.later(2 * MINUTE)
        look()
        look()
        assertTrue(clock.view.value.timer(id)?.running == true)
        assertEquals(listOf("soft sign"), ports.heard)
        assertEquals(ports.elapsedMs + 20 * MINUTE, ports.lookAt)
    }

    @Test
    fun `while another timer's end sounds there is no soft sign`() {
        val ends = start(1)
        val waits = start(20)
        clock.tell(ClockEvent.Timer(waits, TimerAsk.PauseFor(MINUTE)), "test")
        ports.later(MINUTE)
        look()
        assertEquals(setOf(ends), clock.sounding.value)
        assertTrue(clock.view.value.timer(waits)?.running == true)
        assertEquals(listOf("sound"), ports.heard)
    }

    @Test
    fun `a hold under the padlock pauses and goes on, and nothing else gets through`() {
        val id = start(5)
        padlock.set(true, "test")
        clock.heldUnderThePadlock(id)
        assertFalse(clock.view.value.timer(id)?.running == true)
        listOf(TimerAsk.GoOn, TimerAsk.Take(), TimerAsk.Finish, TimerAsk.PauseFor(MINUTE)).forEach {
            assertTrue("$it", clock.tell(ClockEvent.Timer(id, it), "a notification").refused)
        }
        listOf(ClockEvent.PauseAll, ClockEvent.GoOnAll, ClockEvent.EmptyPast, ClockEvent.KeepStopwatch).forEach {
            assertTrue("$it", clock.tell(it, "test").refused)
        }
        clock.heldUnderThePadlock(id)
        assertTrue(clock.view.value.timer(id)?.running == true)
        assertTrue(padlock.locked.value)
        ports.later(5 * MINUTE)
        look()
        assertNull(clock.heldUnderThePadlock(id))
        assertNull(clock.heldUnderThePadlock("unknown"))
    }

    @Test
    fun `finished early makes no sound, and what ended lately is only counted in a report`() {
        val id = start(5)
        clock.tell(ClockEvent.Timer(id, TimerAsk.Finish), "test")
        assertEquals(emptyList<String>(), ports.heard)
        assertEquals(1, clock.view.value.past.size)
        clock.tell(ClockEvent.Remove(id), "test")
        assertTrue(clock.diagnostics.getValue("clock.ready").contains("1 that ended lately"))
        assertFalse(clock.diagnostics.values.any { "Eggs" in it })
    }
}
