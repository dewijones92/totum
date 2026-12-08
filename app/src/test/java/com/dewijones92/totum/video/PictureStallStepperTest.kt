package com.dewijones92.totum.video

import com.dewijones92.totum.domain.PictureRung
import com.dewijones92.totum.playback.PictureStall
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

class PictureStallStepperTest {

    private val announced = mutableListOf<PictureRung>()
    private val handled = mutableListOf<Boolean>()
    private val asked = mutableListOf<String>()
    private val decoderSpeeds = mutableListOf<Float?>()

    private fun stepper(answer: PictureRung?) = PictureStallStepper(
        CoroutineScope(Dispatchers.Unconfined),
        stepDown = { id, _, _, decoderSpeed ->
            asked += id
            decoderSpeeds += decoderSpeed
            answer
        },
        announce = { announced += it },
        handled = { handled += it },
    )

    @Test
    fun `a step is announced once and reported as taken`() = runTest {
        stepper(PictureRung(720, 30)).onStall(PictureStall("v1", 10_000, "no frame"))

        assertEquals(listOf("v1"), asked)
        assertEquals(listOf(PictureRung(720, 30)), announced)
        assertEquals(listOf(true), handled)
    }

    @Test
    fun `a decoder cause and its speed reach the one step down path, a network cause carries none`() = runTest {
        stepper(PictureRung(1440, 60)).onStall(PictureStall("v1", 0, "buffering with 46 s loaded", 2.0f))
        stepper(PictureRung(720, 30)).onStall(PictureStall("v2", 10_000, "frozen position"))

        assertEquals(listOf<Float?>(2.0f, null), decoderSpeeds)
    }

    @Test
    fun `nothing lower says nothing to the person and tells the judge it gave up`() = runTest {
        stepper(null).onStall(PictureStall("v1", 10_000, "no frame"))

        assertEquals(emptyList<PictureRung>(), announced)
        assertEquals(listOf(false), handled)
    }

    @Test
    fun `each reported stall in the flow is answered`() = runTest {
        stepper(PictureRung(480, null)).follow(
            flowOf(PictureStall("v1", 10_000, "a"), PictureStall("v2", 11_000, "b")),
        ).join()

        assertEquals(listOf("v1", "v2"), asked)
        assertEquals(listOf(true, true), handled)
    }
}
