package com.dewijones92.totum.notifications

import android.app.Notification
import android.content.Context
import android.content.pm.PackageManager
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.dewijones92.totum.R
import com.dewijones92.totum.domain.DownloadFacts
import com.dewijones92.totum.domain.DownloadPhase
import com.dewijones92.totum.domain.ItemShields
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.Transfer
import com.dewijones92.totum.domain.TransferPlace
import com.dewijones92.totum.domain.titleOf
import com.dewijones92.totum.downloads.DownloadsRequests
import com.dewijones92.totum.downloads.DownloadsSection
import com.dewijones92.totum.ui.common.FACT_SEPARATOR
import com.dewijones92.totum.ui.common.ToldDownload
import com.dewijones92.totum.ui.common.mainFacts
import com.dewijones92.totum.ui.common.orNone
import com.dewijones92.totum.ui.common.toldPillar
import com.dewijones92.totum.ui.common.transferRoute
import com.dewijones92.totum.ui.common.transferText

internal class RunningDownloadNotifications(
    private val context: Context,
    private val manager: NotificationManagerCompat,
    private val fromHome: (MediaItemId) -> Boolean,
    private val factsOf: (MediaItemId) -> DownloadFacts? = { null },
    private val base: () -> NotificationCompat.Builder,
) {
    private val posted = mutableSetOf<NoticeKey>()

    fun post(running: List<RunningDownload>) {
        if (ContextCompat.checkSelfPermission(context, android.Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            return
        }
        val now = running.associateBy { childKey(it.item.id) }
        (posted - now.keys).forEach { manager.clear(it) }
        posted.retainAll(now.keys)
        now.forEach { (key, download) ->
            manager.post(key, child(download))
            posted += key
        }
    }

    fun percentText(download: RunningDownload): String {
        val resources = context.resources
        val transfer = Transfer.running(
            if (fromHome(download.item.id)) TransferPlace.PI else TransferPlace.WEB,
            TransferPlace.PHONE,
            download.percent,
        ).copy(hold = download.phase.takeUnless { it == DownloadPhase.Receiving })
        if (transfer.hold != null) return transferText(resources, transfer)
        val head = when (download.percent) {
            null -> transferRoute(resources, transfer)
            else -> transferText(resources, transfer)
        }
        return (listOf(head) + mainFacts(resources, download.told(transfer))).joinToString(FACT_SEPARATOR)
    }

    private fun RunningDownload.told(transfer: Transfer) = ToldDownload(
        item.toldPillar,
        TransferPlace.PHONE,
        factsOf(item.id).orNone(),
        transfer,
        downloadedBytes,
        totalBytes,
    )

    private fun child(download: RunningDownload): Notification = base()
        .setContentTitle(ItemShields.titleOf(download.item))
        .setContentText(percentText(download))
        .setStyle(NotificationCompat.BigTextStyle().bigText(percentText(download)))
        .setProgress(PROGRESS_MAX, download.percent ?: 0, download.percent == null)
        .setContentIntent(DownloadsRequests.pendingIntent(context, DownloadsSection.IN_PROGRESS))
        .addAction(
            android.R.drawable.ic_menu_close_clear_cancel,
            context.getString(R.string.downloads_cancel),
            DownloadCancelReceiver.cancelIntent(context, download.item.id),
        )
        .addQueueActions(context, listOf(download.item.id))
        .setOngoing(true)
        .setSilent(true)
        .setOnlyAlertOnce(true)
        .build()

    private fun childKey(id: MediaItemId) = NoticeKey(NoticeKind.DOWNLOAD_RUNNING, id.value)

    private companion object {
        const val PROGRESS_MAX = 100
    }
}
