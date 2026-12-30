package com.dewijones92.totum.update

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
import com.dewijones92.totum.data.update.FetchReason
import com.dewijones92.totum.data.update.Release
import com.dewijones92.totum.notifications.DownloadNotifications

internal fun logsProgressAt(percent: Int?): Boolean = percent == null || percent % LOG_EVERY_PERCENT == 0

private const val LOG_EVERY_PERCENT = 10

interface UpdateNews {
    fun downloading(release: Release, percent: Int)
    fun ready(release: Release)
    fun refused(release: Release, why: String)
    fun failed(release: Release, why: String)
    fun stopped()

    /** Why this version is fetched rather than the newest there is, in words for the progress strip. */
    fun why(reason: FetchReason): String?
}

class UpdateNotices(private val context: Context) : UpdateNews {

    override fun downloading(release: Release, percent: Int) {
        val title = context.getString(R.string.update_notice_downloading, release.version.toString())
        post(release, title, ongoing = true, percent = percent)
    }

    override fun ready(release: Release) =
        post(release, context.getString(R.string.update_notice_ready, release.version.toString()))

    override fun refused(release: Release, why: String) =
        post(release, context.getString(R.string.update_notice_refused, release.version.toString(), why))

    override fun failed(release: Release, why: String) =
        post(release, context.getString(R.string.update_notice_failed, release.version.toString(), why))

    override fun stopped() {
        runCatching { NotificationManagerCompat.from(context).cancel(NOTICE_ID) }
            .onFailure { Diag.warn(TAG, "download notice not cleared", it) }
    }

    override fun why(reason: FetchReason): String? = when (reason) {
        FetchReason.NEWEST -> null
        FetchReason.NEWEST_KNOWN -> context.getString(R.string.out_of_date_known_only)
        FetchReason.FINISHING -> context.getString(R.string.out_of_date_finishing)
    }

    private fun post(release: Release, title: String, ongoing: Boolean = false, percent: Int? = null) {
        if (logsProgressAt(percent)) {
            Diag.log(TAG, "notice for v${release.version}: $title${percent?.let { " ($it%)" }.orEmpty()}")
        }
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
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
            .setSmallIcon(
                if (ongoing) android.R.drawable.stat_sys_download else android.R.drawable.stat_sys_download_done
            )
            .setContentTitle(title)
            .setContentIntent(open)
            .setOngoing(ongoing)
            .setAutoCancel(!ongoing)
            .setSilent(ongoing)
            .setOnlyAlertOnce(ongoing)
            .apply { percent?.let { setProgress(PROGRESS_MAX, it, false) } }
            .build()
        runCatching { NotificationManagerCompat.from(context).notify(NOTICE_ID, notice) }
            .onFailure { Diag.warn(TAG, "update notice not posted", it) }
    }

    private companion object {
        const val TAG = "update"
        const val NOTICE_ID = 7_800_001
        const val PROGRESS_MAX = 100
    }
}
