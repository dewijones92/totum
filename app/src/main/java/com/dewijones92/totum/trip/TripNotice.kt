package com.dewijones92.totum.trip

import android.Manifest
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.dewijones92.totum.MainActivity
import com.dewijones92.totum.R
import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.domain.ItemShield
import com.dewijones92.totum.domain.ItemShields
import com.dewijones92.totum.domain.titleOf
import com.dewijones92.totum.notifications.DownloadNotifications

private const val MAX_LISTED = 3

internal data class TripNoticeText(val title: String, val lines: List<String>)

internal data class NotFetchedLine(val title: String, val why: String)

internal fun notFetchedLines(verdict: TripVerdict, shield: ItemShield = ItemShields): List<NotFetchedLine> =
    verdict.notFetched.take(MAX_LISTED).map { NotFetchedLine(shield.titleOf(it.item.item), it.why) }

internal fun tripNoticeText(context: Context, verdict: TripVerdict): TripNoticeText {
    val res = context.resources
    val title = when (verdict.readiness) {
        Readiness.READY -> res.getQuantityString(R.plurals.trip_notice_ready, verdict.ready, verdict.ready)
        Readiness.EVERYTHING_BUT_LOW_SPACE ->
            res.getQuantityString(R.plurals.trip_notice_ready_low_space, verdict.ready, verdict.ready)
        Readiness.NOT_ALL ->
            res.getQuantityString(R.plurals.trip_notice_partial, verdict.ready, verdict.ready, verdict.wanted)
    }
    val lines = buildList {
        if (verdict.stillToCome > 0) {
            add(res.getQuantityString(R.plurals.trip_notice_still_to_come, verdict.stillToCome, verdict.stillToCome))
        }
        notFetchedLines(verdict).forEach {
            add(context.getString(R.string.trip_notice_not_fetched, it.title, it.why))
        }
        val more = verdict.notFetched.size - MAX_LISTED
        if (more > 0) add(res.getQuantityString(R.plurals.trip_notice_more_not_fetched, more, more))
        if (verdict.lowSpace && verdict.readiness == Readiness.NOT_ALL) add(context.getString(R.string.trip_low_space))
    }
    return TripNoticeText(title, lines)
}

internal class TripNotice(private val context: Context) {

    fun post(verdict: TripVerdict) {
        val text = tripNoticeText(context, verdict)
        Diag.log(TAG, "dewidebug trip departure notice: \"${text.title}\" lines=${text.lines.size}")
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            Diag.log(TAG, "dewidebug trip departure notice not shown: notifications are not allowed")
            return
        }
        DownloadNotifications.ensureChannel(context)
        val open = PendingIntent.getActivity(
            context,
            NOTICE_ID,
            Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val notice = NotificationCompat.Builder(context, DownloadNotifications.CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_sys_download_done)
            .setContentTitle(text.title)
            .setContentText(text.lines.firstOrNull())
            .setStyle(NotificationCompat.BigTextStyle().bigText(text.lines.joinToString("\n")))
            .setContentIntent(open)
            .setAutoCancel(true)
            .build()
        runCatching { NotificationManagerCompat.from(context).notify(NOTICE_ID, notice) }
            .onFailure { Diag.warn(TAG, "trip departure notice not posted", it) }
    }

    private companion object {
        const val TAG = "trip"
        const val NOTICE_ID = 7_800_002
    }
}
