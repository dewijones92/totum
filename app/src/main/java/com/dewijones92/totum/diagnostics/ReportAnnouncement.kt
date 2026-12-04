package com.dewijones92.totum.diagnostics

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.widget.Toast
import androidx.annotation.StringRes
import com.dewijones92.totum.R
import com.dewijones92.totum.notifications.HousekeepingNotifier

@StringRes
internal fun ReportFate.toastText(): Int = when (this) {
    ReportFate.Sent -> R.string.report_toast_sent
    is ReportFate.WillRetry -> waitingText()
    is ReportFate.Refused -> R.string.report_refused
    ReportFate.NotWritten -> R.string.report_toast_not_saved
}

@StringRes
private fun ReportFate.WillRetry.waitingText(): Int =
    if (byItself) R.string.report_waiting_by_itself else R.string.report_waiting_by_hand

@StringRes
internal fun ReportFate.rowText(): Int = when (this) {
    ReportFate.Sent -> R.string.settings_diagnostics_sent_ok
    is ReportFate.WillRetry -> waitingText()
    is ReportFate.Refused -> R.string.report_refused
    ReportFate.NotWritten -> R.string.settings_diagnostics_not_saved
}

public fun announceDeliveredReports(context: Context, count: Int) {
    val app = context.applicationContext
    HousekeepingNotifier(app).tell(
        HousekeepingNotifier.REPORTS_DELIVERED_ID,
        app.getString(R.string.report_delivered_title),
        app.resources.getQuantityString(R.plurals.report_delivered_text, count, count),
    )
}

public fun announceReport(context: Context, fate: ReportFate) {
    val app = context.applicationContext
    Handler(Looper.getMainLooper()).post { Toast.makeText(app, fate.toastText(), Toast.LENGTH_LONG).show() }
}
