package com.dewijones92.totum.cli.serve.power

import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.data.targets.TargetPower
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SteppedPowerLostDuringWakeTest {

    private var now = 0L
    private var seenMidWake: TargetPower? = null
    private lateinit var tv: SteppedPower

    init {
        Diag.sink = Diag.Sink { _, _, _, _ -> }
    }

    @After
    fun tearDown() {
        Diag.sink = Diag.Sink { _, _, _, _ -> }
    }

    private val wol = object : WakeStep {
        override val name = "wol"

        override suspend fun run(): Boolean = true
    }

    @Test
    fun `a connection lost while the device is being woken does not say it is asleep`() = runBlocking {
        tv = SteppedPower(
            label = "LG TV",
            wakeSteps = listOf(wol),
            answers = { now >= ANSWERS_AT_MS },
            wakeFailed = "did not wake",
            pause = {
                now += it
                if (now == LOST_AT_MS) {
                    tv.markAsleep()
                    seenMidWake = tv.power
                }
                yield()
            },
            clock = { now },
        )

        assertTrue(tv.ensureAwake())

        assertEquals("the old connection's loss overrode the wake in progress", TargetPower.WAKING, seenMidWake)
        assertEquals(TargetPower.ON, tv.power)
    }

    @Test
    fun `a connection lost while the device is on says it is asleep`() {
        tv = SteppedPower(label = "LG TV", wakeSteps = emptyList(), answers = { true }, wakeFailed = "did not wake")

        tv.markAsleep()

        assertEquals(TargetPower.ASLEEP, tv.power)
    }

    private companion object {
        const val ANSWERS_AT_MS = 5_000L
        const val LOST_AT_MS = 3_000L
    }
}
