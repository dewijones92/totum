package com.dewijones92.totum.data.download

import com.dewijones92.totum.domain.DownloadState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class RetryPolicyTest {

    private var nowMs = 0L
    private val policy = RetryPolicy(clockMs = { nowMs })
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
    fun `being told to wait never gives up, and the next try is not before the wait is over`() {
        val tally = AttemptTally()

        repeat(50) { round ->
            val overAtMs = nowMs + minOf(60L, 1L shl minOf(round, 6)) * 60_000
            val told = DownloadState.Failed("backing off after a bot check", askAgainAtMs = overAtMs)

            val next = policy.decide(told, online = true, tally = tally)

            assertTrue("round $round: $next", next is RetryDecision.WaitThenRetry && next.toldToWait)
            nowMs += (next as RetryDecision.WaitThenRetry).delayMs
            assertTrue("round $round tried at $nowMs, before $overAtMs", nowMs >= overAtMs)
        }
        assertEquals(0, tally.other)
    }

    @Test
    fun `told to wait without a time, or with one that is over, the waits grow as for the network and never end`() {
        val tally = AttemptTally()
        nowMs = 5_000
        val told = listOf(null, 4_000L).map { DownloadState.Failed("not a bot", askAgainAtMs = it) }

        val waits = List(20) { policy.decide(told[it % 2], online = true, tally = tally) }
            .map { (it as RetryDecision.WaitThenRetry).delayMs }

        val steps = RetryPolicy.NETWORK_LADDER_MS
        assertEquals(steps + List(20 - steps.size) { steps.last() }, waits)
    }

    private fun waitAfter(tally: AttemptTally, reason: String, moved: Long, reached: Long): Long {
        val failure = DownloadState.Failed(reason)
        tally.after(Attempt.Failed(failure, bytesKept = 0, totalBytes = null, moved, reached))
        return (policy.decide(failure, online = true, tally = tally) as RetryDecision.WaitThenRetry).delayMs
    }

    @Test
    fun `an attempt that got somewhere starts the network ladder again, and the log still counts them all`() {
        val tally = AttemptTally()
        val (first, second, third) = RetryPolicy.NETWORK_LADDER_MS

        val waits = listOf(0L, 0L, 0L, A_STEP_FORWARD_BYTES, 0L).map { waitAfter(tally, timeout.reason, it, it) }

        assertEquals(listOf(first, second, third, first, second), waits)
        assertEquals(5, tally.withNetwork)
    }

    @Test
    fun `a trickle, or a server that asks for fewer requests, does not start the ladder again`() {
        val slowDown = "HTTP Error 429: Too Many Requests"
        for ((reason, moved) in listOf(timeout.reason to A_STEP_FORWARD_BYTES - 1, slowDown to A_STEP_FORWARD_BYTES)) {
            val tally = AttemptTally()

            val waits = List(3) { waitAfter(tally, reason, moved, reached = moved * (it + 1)) }

            assertEquals(reason, RetryPolicy.NETWORK_LADDER_MS.take(3), waits)
        }
    }

    @Test
    fun `the same bytes fetched again do not start the ladder again, and bytes beyond them do`() {
        val tally = AttemptTally()
        val (first, second, third) = RetryPolicy.NETWORK_LADDER_MS
        val most = 40 * A_STEP_FORWARD_BYTES

        val waits = listOf(most, most, most - 1, most + A_STEP_FORWARD_BYTES).map {
            waitAfter(tally, timeout.reason, moved = it, reached = it)
        }

        assertEquals(listOf(first, second, third, first), waits)
    }

    @Test
    fun `a try that never began does not make the bytes that were here count as new`() {
        val tally = AttemptTally()
        val here = 40 * A_STEP_FORWARD_BYTES

        val waits = listOf(0L to 0L, 1L to here + 1).map { (moved, reached) ->
            waitAfter(tally, timeout.reason, moved, reached)
        }

        assertEquals(RetryPolicy.NETWORK_LADDER_MS.take(2), waits)
    }

    @Test
    fun `bytes that moved do not buy more tries for a failure that is not the network`() {
        val tally = AttemptTally()

        val waits = RetryPolicy.OTHER_LADDER_MS.map {
            waitAfter(tally, odd.reason, moved = A_STEP_FORWARD_BYTES, reached = A_STEP_FORWARD_BYTES)
        }

        assertEquals(RetryPolicy.OTHER_LADDER_MS, waits)
        assertTrue(policy.decide(odd, online = true, tally = tally) is RetryDecision.GiveUp)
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
