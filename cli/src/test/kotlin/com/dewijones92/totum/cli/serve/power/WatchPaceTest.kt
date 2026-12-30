package com.dewijones92.totum.cli.serve.power

import com.dewijones92.totum.common.Diag
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.util.Collections
import java.util.concurrent.Semaphore
import java.util.concurrent.TimeUnit

class WatchPaceTest {

    @Volatile private var now = 0L
    private val phones = PhoneLooks(clock = { now })
    private val pace = WatchPace("LG TV", phones)

    private val logged = Collections.synchronizedList(mutableListOf<String>())

    init {
        val thisTest = Thread.currentThread()
        Diag.sink = Diag.Sink { _, tag, message, _ ->
            // The watching thread another test started still runs, and it logs the same lines.
            if (Thread.currentThread() === thisTest) logged += "[$tag] $message"
        }
    }

    @After
    fun tearDown() {
        Diag.sink = Diag.Sink { _, _, _, _ -> }
    }

    private fun checksInAnHour(everyCheck: () -> Unit = {}): Int {
        val end = now + HOUR_MS
        var checks = 0
        while (now < end) {
            checks++
            everyCheck()
            now += pace.nextLookInMs(QUICK_MS)
        }
        return checks
    }

    @Test
    fun `a TV nobody asks about is checked 60 times an hour, not 720`() {
        assertEquals("the first ten minutes stay quick", 170, checksInAnHour())
        assertEquals(60, checksInAnHour())
    }

    @Test
    fun `a TV a phone keeps asking about is checked as often as before`() {
        assertEquals(720, checksInAnHour { phones.asked() })
    }

    @Test
    fun `a TV that plays or is paused is checked as often as before, with no phone in sight`() {
        pace.inUse = { true }

        assertEquals(720, checksInAnHour())
    }

    @Test
    fun `the first question after a quiet time brings the quick pace back`() {
        now += PhoneLooks.QUIET_AFTER_MS
        assertEquals(WatchPace.SLOW_MS, pace.nextLookInMs(QUICK_MS))

        phones.asked()

        assertEquals(QUICK_MS, pace.nextLookInMs(QUICK_MS))
    }

    @Test
    fun `only the first question after a quiet time asks for a check, not every one`() {
        var checksAskedFor = 0
        phones.onReturn { checksAskedFor++ }
        repeat(3) { phones.asked() }
        assertEquals(0, checksAskedFor)

        now += PhoneLooks.QUIET_AFTER_MS
        repeat(3) { phones.asked() }

        assertEquals(1, checksAskedFor)
    }

    @Test
    fun `the first question after a quiet time starts a check at once, in the middle of the long wait`() {
        val checks = Semaphore(0)
        val power = SteppedPower(
            label = "LG TV",
            wakeSteps = emptyList(),
            answers = {
                checks.release()
                true
            },
            wakeFailed = "did not wake",
            phones = phones,
        )
        now += PhoneLooks.QUIET_AFTER_MS
        power.watch(QUICK_MS)
        assertTrue("the first check", checks.tryAcquire(SOON_S, TimeUnit.SECONDS))

        phones.asked()

        assertTrue("a check for the phone that came back", checks.tryAcquire(SOON_S, TimeUnit.SECONDS))
    }

    @Test
    fun `an update of the Pi does not take these lines for serving, except when something plays`() {
        val script = File("../tools/pi/deploy-when-idle.sh").readText()
        val notServing = Regex("""TOTUM_NOT_SERVED_PATTERN:-'(.*)'\}""").find(script)!!.groupValues[1].toRegex()

        now += PhoneLooks.QUIET_AFTER_MS
        pace.nextLookInMs(QUICK_MS)
        phones.asked()
        pace.nextLookInMs(QUICK_MS)

        assertEquals("slower, a phone, quicker", 3, logged.size)
        assertEquals(emptyList<String>(), logged.filterNot(notServing::containsMatchIn))

        now += PhoneLooks.QUIET_AFTER_MS
        pace.nextLookInMs(QUICK_MS)
        logged.clear()
        pace.inUse = { true }
        pace.nextLookInMs(QUICK_MS)

        assertEquals(1, logged.size)
        assertEquals(emptyList<String>(), logged.filter(notServing::containsMatchIn))
    }

    private companion object {
        const val QUICK_MS = DevicePower.WATCH_MS
        const val HOUR_MS = 3_600_000L
        const val SOON_S = 4L
    }
}
