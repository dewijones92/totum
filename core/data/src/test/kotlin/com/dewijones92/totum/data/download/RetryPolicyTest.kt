package com.dewijones92.totum.data.download

import com.dewijones92.totum.domain.DownloadState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class RetryPolicyTest {

    private val policy = RetryPolicy()
    private val timeout = DownloadState.Failed("Read timed out. (read timeout=45)")
    private val odd = DownloadState.Failed("something odd happened")

    @Test
    fun `a failure that can never succeed gives up at once, with or without a connection`() {
        val gone = DownloadState.Failed("ERROR: Video unavailable")

        assertTrue(policy.decide(gone, online = true, tally = AttemptTally()) is RetryDecision.GiveUp)
        assertTrue(policy.decide(gone, online = false, tally = AttemptTally()) is RetryDecision.GiveUp)
    }

    @Test
    fun `a full disk gives up at once`() {
        val full = DownloadState.Failed("[Errno 28] No space left on device")

        assertTrue(policy.decide(full, online = true, tally = AttemptTally()) is RetryDecision.GiveUp)
    }

    @Test
    fun `with no signal every failure is a pause, however many there are, and none is counted`() {
        val tally = AttemptTally()

        repeat(50) { assertTrue(policy.decide(odd, online = false, tally = tally) is RetryDecision.PauseForSignal) }
        repeat(50) { assertTrue(policy.decide(timeout, online = false, tally = tally) is RetryDecision.PauseForSignal) }

        assertEquals(0, tally.withNetwork)
        assertEquals(0, tally.other)
        assertEquals(100, tally.pausedForSignal)
    }

    @Test
    fun `a network failure with a connection climbs the ladder and then waits as long again for ever`() {
        val tally = AttemptTally()

        val waits = (1..RetryPolicy.NETWORK_LADDER_MS.size + 40).map {
            val decision = policy.decide(timeout, online = true, tally = tally)
            assertTrue("it must never give up: $decision", decision is RetryDecision.WaitThenRetry)
            (decision as RetryDecision.WaitThenRetry).delayMs
        }

        assertEquals(RetryPolicy.NETWORK_LADDER_MS, waits.take(RetryPolicy.NETWORK_LADDER_MS.size))
        assertTrue(waits.drop(RetryPolicy.NETWORK_LADDER_MS.size).all { it == RetryPolicy.NETWORK_LADDER_MS.last() })
    }

    @Test
    fun `a failure that is not the network gives up after its own short ladder`() {
        val tally = AttemptTally()

        val steps = RetryPolicy.OTHER_LADDER_MS.size + 1
        val decisions = (1..steps).map { policy.decide(odd, online = true, tally = tally) }

        assertEquals(
            RetryPolicy.OTHER_LADDER_MS,
            decisions.take(RetryPolicy.OTHER_LADDER_MS.size).map { (it as RetryDecision.WaitThenRetry).delayMs },
        )
        assertTrue(decisions.last() is RetryDecision.GiveUp)
    }

    @Test
    fun `the two ladders are counted apart, and pauses for signal are counted in neither`() {
        val tally = AttemptTally()

        policy.decide(timeout, online = true, tally = tally)
        policy.decide(odd, online = true, tally = tally)
        policy.decide(odd, online = false, tally = tally)

        assertEquals(1, tally.withNetwork)
        assertEquals(1, tally.other)
        assertEquals(1, tally.pausedForSignal)
    }
}
