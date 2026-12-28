package com.dewijones92.totum.polite

import com.dewijones92.totum.common.BotBackOff
import com.dewijones92.totum.common.PoliteGate
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PolitenessTest {
    private var clock = 0L
    private val polite = Politeness(
        gate = PoliteGate(now = { clock }, sleep = { clock += it }),
        botBackOff = BotBackOff { clock },
        now = { clock },
    )

    @Test
    fun `a bot check asks to wait until its back-off ends`() {
        assertFalse(polite.asksToWait)

        polite.botBackOff.refused("a lookup")
        assertTrue(polite.asksToWait)
        assertFalse("it is not a slow-down of every call", polite.quiet)

        clock += ONE_MINUTE_AND_A_BIT
        assertFalse(polite.asksToWait)
    }

    @Test
    fun `too many requests ask to wait too`() {
        polite.gate.tooManyRequests("a lookup", retryAfterMs = null)

        assertTrue(polite.asksToWait)
    }

    private companion object {
        const val ONE_MINUTE_AND_A_BIT = 60_001L
    }
}
