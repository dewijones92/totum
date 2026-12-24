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
}
