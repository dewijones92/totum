package com.dewijones92.totum.diagnostics

public interface ReportRetryScheduler {
    public fun schedule(reason: String, delayMs: Long, replaceWaiting: Boolean)
}

public object NoReportRetry : ReportRetryScheduler {
    override fun schedule(reason: String, delayMs: Long, replaceWaiting: Boolean) = Unit
}
