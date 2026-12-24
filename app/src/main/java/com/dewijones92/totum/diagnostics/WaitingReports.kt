package com.dewijones92.totum.diagnostics

/** What became of the extra details (the state) of the last report whose details are over and done with. */
public enum class DetailsEnd { SENT, LEFT_OUT }

/** [why] is about reports that have not gone. [detailsWhy] is about the details of reports that have. */
public data class WaitingReports(
    val reports: Int,
    val statesOnly: Int,
    val kb: Long,
    val willSendByItself: Boolean,
    val why: WaitReason? = null,
    val percentSent: Int? = null,
    val detailsWhy: WaitReason? = null,
    val detailsEnd: DetailsEnd? = null,
    val sendingNow: Boolean = false,
) {
    val any: Boolean get() = reports > 0 || statesOnly > 0

    public companion object {
        public val NONE: WaitingReports = WaitingReports(reports = 0, statesOnly = 0, kb = 0, willSendByItself = true)
    }
}
