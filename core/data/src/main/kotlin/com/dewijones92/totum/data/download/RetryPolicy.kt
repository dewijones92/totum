package com.dewijones92.totum.data.download

import com.dewijones92.totum.domain.DownloadFailureCause
import com.dewijones92.totum.domain.DownloadState
import com.dewijones92.totum.domain.cause

public data class RetryPlan(public val attempt: Int, public val of: Int, public val atMs: Long)

internal class AttemptTally {
    var withNetwork: Int = 0
    var other: Int = 0
    var pausedForSignal: Int = 0
    private var networkSteps = 0
    private var furthest = 0L

    fun after(failed: Attempt.Failed) {
        val gained = minOf(failed.bytesMoved, failed.bytesReached - furthest)
        furthest = maxOf(furthest, failed.bytesReached)
        if (gained >= A_STEP_FORWARD_BYTES && !failed.askedToSlowDown) networkSteps = 0
    }

    fun nextNetworkStep(): Int {
        withNetwork++
        return ++networkSteps
    }
}

internal sealed interface RetryDecision {
    data class PauseForSignal(val pauses: Int) : RetryDecision

    data class WaitThenRetry(val delayMs: Long, val attempt: Int, val of: Int) : RetryDecision

    data class GiveUp(val why: String) : RetryDecision
}

internal class RetryPolicy(
    private val networkLadderMs: List<Long> = NETWORK_LADDER_MS,
    private val otherLadderMs: List<Long> = OTHER_LADDER_MS,
) {
    fun decide(failure: DownloadState.Failed, online: Boolean, tally: AttemptTally): RetryDecision {
        val cause = failure.cause
        return when {
            cause == DownloadFailureCause.PERMANENT -> RetryDecision.GiveUp("it can never be fetched by this account")
            cause == DownloadFailureCause.OUT_OF_SPACE -> RetryDecision.GiveUp("the phone is out of space")
            !online -> RetryDecision.PauseForSignal(++tally.pausedForSignal)
            cause == DownloadFailureCause.NETWORK -> {
                val attempt = tally.nextNetworkStep()
                val delayMs = networkLadderMs[minOf(attempt, networkLadderMs.size) - 1]
                RetryDecision.WaitThenRetry(delayMs, attempt, networkLadderMs.size)
            }
            else -> {
                val attempt = ++tally.other
                if (attempt > otherLadderMs.size) {
                    RetryDecision.GiveUp(
                        "it failed ${otherLadderMs.size} times with a connection, for a reason that is not the network",
                    )
                } else {
                    RetryDecision.WaitThenRetry(otherLadderMs[attempt - 1], attempt, otherLadderMs.size)
                }
            }
        }
    }

    internal companion object {
        val NETWORK_LADDER_MS: List<Long> = listOf(15_000L, 60_000L, 240_000L, 900_000L, 1_800_000L)
        val OTHER_LADDER_MS: List<Long> = listOf(30_000L, 120_000L, 480_000L, 1_920_000L)
    }
}
