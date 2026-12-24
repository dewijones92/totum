package com.dewijones92.totum.diagnostics

/** How far a report has got: gone, gone with its extra details (the state), gone for good without them, or refused. */
public enum class ReportEnd { SENT, SENT_WITH_DETAILS, SENT_WITHOUT_DETAILS, REFUSED }

/**
 * [why] is about reports that have not gone. [detailsWhy] is about the details of reports that have.
 * [newest] is what became of the newest report that has gone or been refused since the app started.
 */
public data class WaitingReports(
    val reports: Int,
    val statesOnly: Int,
    val kb: Long,
    val willSendByItself: Boolean,
    val why: WaitReason? = null,
    val percentSent: Int? = null,
    val detailsWhy: WaitReason? = null,
    val newest: ReportEnd? = null,
    val sendingNow: Boolean = false,
) {
    val any: Boolean get() = reports > 0 || statesOnly > 0

    public companion object {
        public val NONE: WaitingReports = WaitingReports(reports = 0, statesOnly = 0, kb = 0, willSendByItself = true)
    }
}
