package com.dewijones92.totum.cli.serve.power

import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.data.targets.TargetPower
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Collections

class SteppedPowerSwitchOffTest {

    private var now = 0L
    private val ran = mutableListOf<String>()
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

    private val switchOff = object : PowerOff {
        override val name = "standby"

        override suspend fun run(): String? = null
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
            assertNull(tv.switchOff())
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
        assertNull(tv.switchOff())
        now = 60_000

        assertTrue(tv.ensureAwake())

        assertTrue("nothing needed sending: $ran", ran.isEmpty())
        assertEquals(TargetPower.ON, tv.power)
    }
}
