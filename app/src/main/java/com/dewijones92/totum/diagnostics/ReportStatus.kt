package com.dewijones92.totum.diagnostics

import android.content.res.Resources
import androidx.annotation.PluralsRes
import androidx.annotation.StringRes
import com.dewijones92.totum.R

/** The one line that says how reports stand (ADR 269): never "sent" and "waiting" about the same report. */
internal sealed interface ReportStatus {
    data class Line(@param:StringRes val text: Int) : ReportStatus

    data class Counted(@param:PluralsRes val text: Int, val reports: Int, val number: Long? = null) : ReportStatus

    fun words(resources: Resources): String = when (this) {
        is Line -> resources.getString(text)
        is Counted ->
            if (number == null) {
                resources.getQuantityString(text, reports, reports)
            } else {
                resources.getQuantityString(text, reports, reports, number)
            }
    }

    companion object {
        /** [last] is what became of a report sent from the screen that asks, or null when it has sent none. */
        fun of(last: ReportFate?, waiting: WaitingReports): ReportStatus? = when {
            last is ReportFate.Refused || last is ReportFate.NotWritten -> Line(last.rowText())
            waiting.reports > 0 -> reportsWaiting(waiting)
            last != null && waiting.newest == ReportEnd.REFUSED -> Line(R.string.report_refused)
            waiting.statesOnly > 0 -> detailsWaiting(waiting)
            last == null -> null
            else -> Line(waiting.newest?.text() ?: last.rowText())
        }

        private fun reportsWaiting(waiting: WaitingReports): ReportStatus {
            val percent = waiting.percentSent
            return when {
                !waiting.willSendByItself ->
                    Counted(R.plurals.settings_waiting_reports_by_hand, waiting.reports, waiting.kb)
                percent != null ->
                    Counted(R.plurals.settings_waiting_reports_part_sent, waiting.reports, percent.toLong())
                else -> Counted(reportsText(waiting.why), waiting.reports, waiting.kb)
            }
        }

        private fun detailsWaiting(waiting: WaitingReports): ReportStatus {
            val percent = waiting.percentSent
            return when {
                percent != null && (waiting.willSendByItself || waiting.sendingNow) ->
                    Counted(R.plurals.report_status_details_part_sent, waiting.statesOnly, percent.toLong())
                waiting.sendingNow && waiting.detailsWhy == null ->
                    Counted(R.plurals.report_status_details_on_their_way, waiting.statesOnly)
                !waiting.willSendByItself ->
                    Counted(R.plurals.report_status_details_by_hand, waiting.statesOnly)
                else -> Counted(detailsText(waiting.detailsWhy), waiting.statesOnly)
            }
        }
    }
}

@StringRes
private fun ReportEnd.text(): Int = when (this) {
    ReportEnd.SENT -> R.string.report_status_sent
    ReportEnd.SENT_WITH_DETAILS -> R.string.report_status_all_sent
    ReportEnd.SENT_WITHOUT_DETAILS -> R.string.report_status_details_left_out
    ReportEnd.REFUSED -> R.string.report_refused
}

@PluralsRes
private fun reportsText(why: WaitReason?): Int = when (why) {
    WaitReason.NO_NETWORK -> R.plurals.settings_waiting_reports_no_network
    WaitReason.PI_NO_REPLY -> R.plurals.settings_waiting_reports_pi_no_reply
    WaitReason.PI_ERROR -> R.plurals.settings_waiting_reports_pi_error
    WaitReason.PART_SENT,
    WaitReason.OUT_OF_MEMORY,
    WaitReason.LOW_MEMORY,
    WaitReason.STATE_NOT_GATHERED,
    null,
    -> R.plurals.settings_waiting_reports_by_itself
}

@PluralsRes
private fun detailsText(why: WaitReason?): Int = when (why) {
    WaitReason.LOW_MEMORY, WaitReason.OUT_OF_MEMORY -> R.plurals.report_status_details_low_memory
    WaitReason.NO_NETWORK -> R.plurals.report_status_details_no_network
    WaitReason.PI_NO_REPLY -> R.plurals.report_status_details_pi_no_reply
    WaitReason.PI_ERROR -> R.plurals.report_status_details_pi_error
    WaitReason.STATE_NOT_GATHERED -> R.plurals.report_status_details_not_gathered
    WaitReason.PART_SENT, null -> R.plurals.report_status_details_by_itself
}
