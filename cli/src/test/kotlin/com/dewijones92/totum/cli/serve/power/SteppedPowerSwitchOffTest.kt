package com.dewijones92.totum.cli.serve.power

import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.data.targets.TargetPower
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Collections

class SteppedPowerSwitchOffTest {

    private var now = 0L
    private val ran = mutableListOf<String>()
    private val switchedOffAt = mutableListOf<Long>()
    private val logged = Collections.synchronizedList(mutableListOf<String>())

    init {
        Diag.sink = Diag.Sink { _, _, message, _ -> logged += message }
    }

    @After
    fun tearDown() {
        Diag.sink = Diag.Sink { _, _, _, _ -> }
    }

    private val wol = object : WakeStep {
        override val name = "wol"

        override suspend fun run(): Boolean {
            ran += "wol@$now"
            return true
        }
    }

    private var answer: OffAnswer = OffAnswer.Off

    private val switchOff = object : PowerOff {
        override val name = "standby"

        override suspend fun run(): OffAnswer {
            switchedOffAt += now
            return answer
        }
    }

    private fun power(stillAnsweringUntilMs: Long) = SteppedPower(
        label = "LG TV",
        wakeSteps = listOf(wol),
        answers = { now < stillAnsweringUntilMs || ran.isNotEmpty() },
        wakeFailed = "did not wake",
        off = switchOff,
        pause = {
            now += it
            yield()
        },
        clock = { now },
    )

    @Test
    fun `a wake asked for just after the device was switched off is not skipped because it still answers`() =
        runBlocking {
            val tv = power(stillAnsweringUntilMs = 3_000)
            assertEquals(OffAnswer.Off, tv.switchOff())
            now = 2_000

            val awake = tv.ensureAwake()

            assertTrue(awake)
            assertEquals("the wake was skipped on a device that was only still answering: $ran", 1, ran.size)
            assertEquals(TargetPower.ON, tv.power)
            val said = logged.toList().joinToString("\n")
            assertTrue(said, said.contains("switched off just now"))
        }

    @Test
    fun `a device that answers long after it was switched off is simply awake`() = runBlocking {
        val tv = power(stillAnsweringUntilMs = Long.MAX_VALUE)
        assertEquals(OffAnswer.Off, tv.switchOff())
        now = 60_000

        assertTrue(tv.ensureAwake())

        assertTrue("nothing needed sending: $ran", ran.isEmpty())
        assertEquals(TargetPower.ON, tv.power)
    }

    /** A TV that says it is off for some seconds after a wake, and then comes on. */
    private fun comingOn(awakeFromMs: Long, unsure: Boolean) = SteppedPower(
        label = "LG TV",
        wakeSteps = listOf(wol),
        answers = { now >= awakeFromMs },
        wakeFailed = "did not wake",
        off = switchOff,
        unsure = { unsure && ran.isEmpty() },
        pause = {
            now += it
            yield()
        },
        clock = { now },
    )

    @Test
    fun `a device that was only asked, or that failed, is not taken for asleep`() = runBlocking {
        listOf(OffAnswer.Asked, OffAnswer.Failed("no answer")).forEach { said ->
            answer = said
            val tv = power(stillAnsweringUntilMs = Long.MAX_VALUE)

            assertEquals(said, tv.switchOff())

            assertEquals("$said", TargetPower.ON, tv.power)
        }
    }

    @Test
    fun `a TV that slept before it was woken unheard is not called off by a switch off that is not certain`() =
        runBlocking {
            listOf(OffAnswer.Asked, OffAnswer.Failed("no answer")).forEach { said ->
                answer = said
                var maybeOn = false
                val tv = SteppedPower(
                    label = "LG TV",
                    wakeSteps = listOf(wol),
                    answers = { false },
                    wakeFailed = "did not wake",
                    off = switchOff,
                    unsure = { maybeOn },
                    pause = { now += it },
                    clock = { now },
                )
                tv.refresh()
                tv.switchOff()
                assertEquals("$said, and nothing answers", TargetPower.ASLEEP, tv.power)
                maybeOn = true
                assertTrue(tv.ensureAwake())

                tv.switchOff()
                assertEquals("$said", TargetPower.ON, tv.power)
            }
        }

    private fun neverComesOn() = SteppedPower(
        label = "LG TV",
        wakeSteps = listOf(wol),
        answers = { false },
        wakeFailed = "did not wake",
        off = switchOff,
        timeoutMs = 45_000,
        pause = {
            now += it
            yield()
        },
        clock = { now },
    )

    @Test
    fun `a switch off that comes while a wake is waited for ends that wait`() = runBlocking {
        val tv = neverComesOn()

        val waking = async { tv.ensureAwake() }
        val off = async { tv.switchOff() }

        assertFalse(waking.await())
        assertEquals(OffAnswer.Off, off.await())
        assertEquals("only the wait for the wake to arrive", listOf(SteppedPower.WAKE_ARRIVES_MS), switchedOffAt)
    }

    @Test
    fun `the switch off of a stick ends the wait for its TV too`() = runBlocking {
        val tv = neverComesOn()
        val stick = SteppedPower(
            label = "Kodi",
            wakeSteps = emptyList(),
            answers = { true },
            wakeFailed = "did not wake",
            readySteps = listOf(ShownOnStep(tv, "LG TV", null, null)),
            off = SwitchOffDisplay(tv, "LG TV"),
            clock = { now },
        )

        val waking = async { stick.ensureAwake() }
        val off = async { stick.switchOff() }
        waking.await()
        off.await()

        assertEquals(listOf(SteppedPower.WAKE_ARRIVES_MS), switchedOffAt)
    }

    @Test
    fun `a switch off just after a wake waits until the TV can be told, or it would come on after it`() = runBlocking {
        val tv = comingOn(awakeFromMs = 5_000, unsure = true)
        assertTrue("sent and not waited for", tv.ensureAwake())
        assertEquals(0L, now)

        assertEquals(OffAnswer.Off, tv.switchOff())

        assertEquals(listOf(5_000L), switchedOffAt)
        assertEquals(TargetPower.ASLEEP, tv.power)
    }

    @Test
    fun `a TV that never comes on does not hold the switch off for long`() = runBlocking {
        val tv = comingOn(awakeFromMs = Long.MAX_VALUE, unsure = true)
        tv.ensureAwake()

        tv.switchOff()

        assertEquals(listOf(SteppedPower.WAKE_ARRIVES_MS), switchedOffAt)
    }
}
