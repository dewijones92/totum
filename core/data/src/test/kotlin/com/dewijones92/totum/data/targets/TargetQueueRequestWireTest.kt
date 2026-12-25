package com.dewijones92.totum.data.targets

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test

class TargetQueueRequestWireTest {

    @Test
    fun `a timer travels with a queue request, and a request without one does not mention it`() {
        val ask = TargetSleepAsk(SleepKind.AFTER_TIME, seconds = 900, switchOff = true, treat = true)
        val request = TargetQueueRequest(emptyList(), QueueMode.REPLACE, sleep = ask)

        val back = TargetsJson.decodeFromString(
            TargetQueueRequest.serializer(),
            TargetsJson.encodeToString(TargetQueueRequest.serializer(), request)
        )
        val plain = TargetsJson.encodeToString(TargetQueueRequest.serializer(), request.copy(sleep = null))

        assertEquals(ask, back.sleep)
        assertFalse(plain, "sleep" in plain)
        assertNull(TargetsJson.decodeFromString(TargetQueueRequest.serializer(), plain).sleep)
    }

    @Test
    fun `an older phone says nothing about places, and that is not the same as having none`() {
        val quiet = wire(TargetQueueRequest(emptyList(), QueueMode.REPLACE))
        val none = wire(TargetQueueRequest(emptyList(), QueueMode.REPLACE, places = emptyMap()))
        val some = wire(TargetQueueRequest(emptyList(), QueueMode.REPLACE, places = mapOf("b" to 720_000, "c" to 0)))

        assertFalse(quiet, "places" in quiet)
        assertNull(read(quiet).places)
        assertEquals(emptyMap<String, Long>(), read(none).places)
        assertEquals(mapOf("b" to 720_000L, "c" to 0L), read(some).places)
    }

    private fun wire(request: TargetQueueRequest) =
        TargetsJson.encodeToString(TargetQueueRequest.serializer(), request)

    private fun read(text: String) = TargetsJson.decodeFromString(TargetQueueRequest.serializer(), text)
}
