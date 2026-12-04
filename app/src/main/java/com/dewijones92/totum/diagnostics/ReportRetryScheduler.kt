package com.dewijones92.totum.diagnostics

public interface ReportRetryScheduler {
    public fun schedule(
        reason: String,
        delayMs: Long,
        replaceWaiting: Boolean,
        settleBeforeReturning: Boolean = false,
    )
}

public object NoReportRetry : ReportRetryScheduler {
    override fun schedule(reason: String, delayMs: Long, replaceWaiting: Boolean, settleBeforeReturning: Boolean) =
        Unit
}
