package com.dewijones92.totum.diagnostics

public data class WaitingReports(
    val reports: Int,
    val statesOnly: Int,
    val kb: Long,
    val willSendByItself: Boolean,
    val why: WaitReason? = null,
) {
    val any: Boolean get() = reports > 0 || statesOnly > 0

    fun line(): WaitingLine? = when {
        reports > 0 -> if (willSendByItself) WaitingLine.REPORTS_BY_ITSELF else WaitingLine.REPORTS_BY_HAND
        statesOnly > 0 -> if (willSendByItself) WaitingLine.STATES_BY_ITSELF else WaitingLine.STATES_BY_HAND
        else -> null
    }

    public companion object {
        public val NONE: WaitingReports = WaitingReports(reports = 0, statesOnly = 0, kb = 0, willSendByItself = true)
    }
}

public enum class WaitingLine { REPORTS_BY_ITSELF, REPORTS_BY_HAND, STATES_BY_ITSELF, STATES_BY_HAND }
