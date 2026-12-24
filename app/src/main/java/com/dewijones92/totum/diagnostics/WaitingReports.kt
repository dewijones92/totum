package com.dewijones92.totum.diagnostics

public data class WaitingReports(
    val reports: Int,
    val statesOnly: Int,
    val kb: Long,
    val willSendByItself: Boolean,
    val why: WaitReason? = null,
    val percentSent: Int? = null,
) {
    val any: Boolean get() = reports > 0 || statesOnly > 0

    fun line(): WaitingLine? = when {
        reports > 0 && !willSendByItself -> WaitingLine.REPORTS_BY_HAND
        reports > 0 -> if (percentSent == null) WaitingLine.REPORTS_BY_ITSELF else WaitingLine.REPORTS_PART_SENT
        statesOnly > 0 && !willSendByItself -> WaitingLine.STATES_BY_HAND
        statesOnly > 0 -> if (percentSent == null) WaitingLine.STATES_BY_ITSELF else WaitingLine.STATES_PART_SENT
        else -> null
    }

    public companion object {
        public val NONE: WaitingReports = WaitingReports(reports = 0, statesOnly = 0, kb = 0, willSendByItself = true)
    }
}

public enum class WaitingLine {
    REPORTS_BY_ITSELF,
    REPORTS_BY_HAND,
    REPORTS_PART_SENT,
    STATES_BY_ITSELF,
    STATES_BY_HAND,
    STATES_PART_SENT,
}
