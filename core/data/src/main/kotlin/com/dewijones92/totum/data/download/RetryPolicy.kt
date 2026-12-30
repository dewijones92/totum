package com.dewijones92.totum.data.download

import com.dewijones92.totum.common.DeviceWord
import com.dewijones92.totum.domain.DownloadFailureCause
import com.dewijones92.totum.domain.DownloadState
import com.dewijones92.totum.domain.cause

public data class RetryPlan(public val attempt: Int, public val of: Int, public val atMs: Long)

internal class AttemptTally {
    var withNetwork: Int = 0
    var other: Int = 0
    var toldToWait: Int = 0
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

    data class WaitThenRetry(
        val delayMs: Long,
        val attempt: Int,
        val of: Int,
        val toldToWait: Boolean = false,
    ) : RetryDecision

    data class GiveUp(val why: String) : RetryDecision
}

internal class RetryPolicy(
    private val networkLadderMs: List<Long> = NETWORK_LADDER_MS,
    private val otherLadderMs: List<Long> = OTHER_LADDER_MS,
    private val clockMs: () -> Long = System::currentTimeMillis,
) {
    fun decide(failure: DownloadState.Failed, online: Boolean, tally: AttemptTally): RetryDecision {
        val cause = failure.cause
        return when {
            cause == DownloadFailureCause.PERMANENT -> RetryDecision.GiveUp("it can never be fetched by this account")
            cause == DownloadFailureCause.OUT_OF_SPACE ->
                RetryDecision.GiveUp("${DeviceWord.thisDevice} is out of space")
            cause == DownloadFailureCause.TOO_BIG_FOR_SOUND ->
                RetryDecision.GiveUp("only a file far too big to be its sound was to be had, and nobody asked for that")
            !online -> RetryDecision.PauseForSignal(++tally.pausedForSignal)
            cause == DownloadFailureCause.TOLD_TO_WAIT -> waitAsTold(failure, ++tally.toldToWait)
            cause == DownloadFailureCause.NETWORK -> {
                val attempt = tally.nextNetworkStep()
                RetryDecision.WaitThenRetry(networkStepMs(attempt), attempt, networkLadderMs.size)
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

    private fun waitAsTold(failure: DownloadState.Failed, attempt: Int): RetryDecision {
        val leftMs = failure.askAgainAtMs?.minus(clockMs())?.takeIf { it > 0 }
        val delayMs = leftMs?.plus(A_MOMENT_LATER_MS) ?: networkStepMs(attempt)
        return RetryDecision.WaitThenRetry(delayMs, attempt, networkLadderMs.size, toldToWait = true)
    }

    private fun networkStepMs(attempt: Int): Long = networkLadderMs[minOf(attempt, networkLadderMs.size) - 1]

    internal companion object {
        const val A_MOMENT_LATER_MS = 1_000L
        val NETWORK_LADDER_MS: List<Long> = listOf(15_000L, 60_000L, 240_000L, 900_000L, 1_800_000L)
        val OTHER_LADDER_MS: List<Long> = listOf(30_000L, 120_000L, 480_000L, 1_920_000L)
    }
}
