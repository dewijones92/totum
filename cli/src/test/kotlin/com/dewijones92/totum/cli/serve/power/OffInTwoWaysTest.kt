package com.dewijones92.totum.cli.serve.power

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class OffInTwoWaysTest {

    private var now = 0L
    private val ran = mutableListOf<String>()

    private inner class Way(override val name: String, val answer: OffAnswer, val can: Boolean = true) : PowerOff {
        override val available: Boolean get() = can

        override suspend fun run(): OffAnswer {
            ran += name
            return answer
        }
    }

    private fun off(first: OffAnswer, second: OffAnswer, isOff: suspend () -> Boolean?) = runBlocking {
        OffInTwoWays("The TV", Way("first", first), Way("second", second), isOff, { now += it }, { now }).run()
    }

    private val failed = OffAnswer.Failed("no answer")

    @Test
    fun `the second way is left alone when the first is sure, or the device is off all the same`() {
        assertEquals(OffAnswer.Off, off(OffAnswer.Off, failed) { null })
        assertEquals(OffAnswer.Off, off(failed, failed) { true })

        assertEquals(listOf("first", "first"), ran)
    }

    @Test
    fun `after the second way the device is watched until it is off`() {
        assertEquals(OffAnswer.Off, off(failed, OffAnswer.Asked) { now >= 4_000 })

        assertEquals(listOf("first", "second"), ran)
        assertEquals(4_000L, now)
    }

    @Test
    fun `a device that does not say is only asked, and one that says it is on did not switch off`() {
        assertEquals(OffAnswer.Asked, off(failed, OffAnswer.Asked) { null })
        assertEquals(
            OffAnswer.Failed("it was asked in two ways and says it is still on"),
            off(OffAnswer.Asked, OffAnswer.Asked) { false },
        )
    }

    @Test
    fun `when neither way got through, both reasons are told, and a first that was taken stays asked`() {
        assertEquals(
            OffAnswer.Failed("no answer; second: it is asleep"),
            off(failed, OffAnswer.Failed("it is asleep")) { null },
        )
        assertEquals(OffAnswer.Asked, off(OffAnswer.Asked, failed) { null })
    }

    @Test
    fun `it can switch off only what the first way can`() {
        val never = Way("first", failed, can = false)

        assertFalse(OffInTwoWays("The TV", never, Way("second", OffAnswer.Asked), { null }).available)
    }
}
