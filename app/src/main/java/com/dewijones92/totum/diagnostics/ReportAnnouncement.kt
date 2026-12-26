package com.dewijones92.totum.diagnostics

import android.content.Context
import androidx.annotation.StringRes
import com.dewijones92.totum.R
import com.dewijones92.totum.notifications.HousekeepingNotifier
import com.dewijones92.totum.tell.Message

/** Short enough for a toast; [rowText] says the same in full, with what to do. */
@StringRes
internal fun ReportFate.toastText(): Int = when (this) {
    ReportFate.Sent -> R.string.report_status_sent
    is ReportFate.WillRetry -> if (byItself) why.toastText() else R.string.report_toast_by_hand
    is ReportFate.Refused -> R.string.report_toast_refused
    ReportFate.NotWritten -> R.string.report_toast_not_saved
    ReportFate.NothingLeft -> R.string.report_status_nothing_waiting
}

@StringRes
private fun WaitReason?.toastText(): Int = when (this) {
    WaitReason.NO_NETWORK -> R.string.report_toast_no_network
    WaitReason.PART_SENT -> R.string.report_toast_part_sent
    WaitReason.PI_NO_REPLY -> R.string.report_toast_pi_no_reply
    WaitReason.PI_ERROR -> R.string.report_toast_pi_error
    WaitReason.OUT_OF_MEMORY,
    WaitReason.LOW_MEMORY,
    WaitReason.STATE_NOT_GATHERED,
    null,
    -> R.string.report_toast_by_itself
}

@StringRes
private fun ReportFate.WillRetry.waitingText(): Int =
    if (byItself) why.waitingText() else R.string.report_waiting_by_hand

/** Only reasons that are about the report itself: its extra details never keep a report waiting. */
@StringRes
internal fun WaitReason?.waitingText(): Int = when (this) {
    WaitReason.NO_NETWORK -> R.string.report_waiting_no_network
    WaitReason.PART_SENT -> R.string.report_waiting_part_sent
    WaitReason.PI_NO_REPLY -> R.string.report_waiting_pi_no_reply
    WaitReason.PI_ERROR -> R.string.report_waiting_pi_error
    WaitReason.OUT_OF_MEMORY,
    WaitReason.LOW_MEMORY,
    WaitReason.STATE_NOT_GATHERED,
    null,
    -> R.string.report_waiting_by_itself
}

@StringRes
internal fun ReportFate.rowText(): Int = when (this) {
    is ReportFate.WillRetry -> waitingText()
    is ReportFate.Refused -> R.string.report_refused
    ReportFate.Sent, ReportFate.NotWritten, ReportFate.NothingLeft -> toastText()
}

public fun announceDeliveredReports(context: Context, count: Int) {
    val app = context.applicationContext
    HousekeepingNotifier(app).tell(
        HousekeepingNotifier.REPORTS_DELIVERED_ID,
        app.resources.getQuantityString(R.plurals.report_delivered_title, count, count),
        app.resources.getQuantityString(R.plurals.report_delivered_text, count),
    )
}

internal fun reportMessage(context: Context, fate: ReportFate): Message {
    val words = context.getString(fate.toastText())
    return when (fate) {
        is ReportFate.Refused, ReportFate.NotWritten -> Message.Failure(words, "report")
        ReportFate.Sent, is ReportFate.WillRetry, ReportFate.NothingLeft -> Message.Plain(words, "report")
    }
}
