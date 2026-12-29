package com.dewijones92.totum.downloads.home

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.dewijones92.totum.R
import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.data.download.LargerThanAsked
import com.dewijones92.totum.data.download.TooBigForItsSound
import com.dewijones92.totum.domain.DownloadRoute
import com.dewijones92.totum.domain.ItemShields
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.TransferPlace
import com.dewijones92.totum.domain.formatBytes
import com.dewijones92.totum.domain.pictureHeightName
import com.dewijones92.totum.domain.titleOf
import com.dewijones92.totum.downloads.DownloadsRequests
import com.dewijones92.totum.downloads.DownloadsSection
import com.dewijones92.totum.notifications.DownloadCancelReceiver
import com.dewijones92.totum.notifications.DownloadNotifications
import com.dewijones92.totum.notifications.NoticeKey
import com.dewijones92.totum.notifications.NoticeKind
import com.dewijones92.totum.notifications.clear
import com.dewijones92.totum.notifications.post
import com.dewijones92.totum.ui.common.sendingToPi
import com.dewijones92.totum.ui.common.transferTitled

class HomeNotifications(private val context: Context) : HomeNotices {

    override fun started(title: String) = post(title, titled(TransferPlace.WEB, title))

    override fun started(title: String, id: MediaItemId) = post(title, titled(TransferPlace.WEB, title), cancel = id)

    override fun ready(title: String) = post(title, context.getString(R.string.home_notice_ready, title))

    override fun refused(title: String, why: String) = post(
        title,
        context.getString(R.string.home_notice_refused, title, why)
    )

    override fun problem(key: String, text: String) = post(key, text)

    override fun waiting(title: String, online: Boolean) = post(
        title,
        context.getString(if (online) R.string.home_notice_waiting else R.string.home_notice_waiting_offline, title),
    )

    override fun waitingWords(title: String): String = context.getString(R.string.home_waiting_label, title)

    fun receivedFromPhone(items: Int, from: List<String>) = post(
        "phone-inbox-new",
        context.resources.getQuantityString(R.plurals.inbox_notice_received, items, items, from.joinToString()),
    )

    override fun noRoomOnPhone(title: String, needsBytes: Long, hasBytes: Long) = post(
        title,
        context.getString(R.string.home_notice_no_room, formatBytes(needsBytes), formatBytes(hasBytes), title),
    )

    override fun notDone(act: HomeAct, titles: List<String>, refusal: String?) {
        val subject = titles.first() + if (titles.size > 1) " +${titles.size - 1}" else ""
        val text = if (refusal != null) {
            context.getString(R.string.home_notice_not_done, subject, refusal)
        } else {
            val unreached = when (act) {
                HomeAct.DELETE -> R.string.home_notice_delete_unreached
                HomeAct.CANCEL -> R.string.home_notice_cancel_unreached
                HomeAct.RETRY -> R.string.home_notice_retry_unreached
            }
            context.getString(unreached, subject)
        }
        post("not-done-${act.name}", text)
    }

    override fun uploading(title: String, percent: Int?) {
        val text = titled(TransferPlace.PHONE, title)
        Diag.log("home", "notice: $text ${percent ?: "?"}%")
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            return
        }
        DownloadNotifications.ensureChannel(context)
        val notice = NotificationCompat.Builder(context, DownloadNotifications.CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_sys_upload)
            .setContentTitle(text)
            .setProgress(PROGRESS_MAX, percent ?: 0, percent == null)
            .setContentIntent(DownloadsRequests.pendingIntent(context, DownloadsSection.AT_HOME))
            .setOngoing(true)
            .setSilent(true)
            .setOnlyAlertOnce(true)
            .build()
        runCatching {
            NotificationManagerCompat.from(context).post(keyOf(title), notice)
        }.onFailure { Diag.warn("home", "upload notice not posted", it) }
    }

    override fun uploadStopped(title: String) {
        runCatching { NotificationManagerCompat.from(context).clear(keyOf(title)) }
            .onFailure { Diag.warn("home", "upload notice not cleared", it) }
    }

    private fun titled(from: TransferPlace, title: String) =
        transferTitled(context.resources, sendingToPi(from), title)

    private fun post(title: String, text: String, cancel: MediaItemId? = null) {
        Diag.log("home", "notice: $text")
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            return
        }
        DownloadNotifications.ensureChannel(context)
        val notice = NotificationCompat.Builder(context, DownloadNotifications.CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_sys_download_done)
            .setContentTitle(text)
            .setContentIntent(DownloadsRequests.pendingIntent(context, DownloadsSection.AT_HOME))
            .setAutoCancel(true)
            .also { builder ->
                cancel?.let {
                    builder.addAction(
                        android.R.drawable.ic_menu_close_clear_cancel,
                        context.getString(R.string.downloads_cancel),
                        DownloadCancelReceiver.cancelIntent(context, it),
                    )
                }
            }
            .build()
        runCatching { NotificationManagerCompat.from(context).post(keyOf(title), notice) }
            .onFailure { Diag.warn("home", "notice not posted", it) }
    }

    private companion object {
        const val PROGRESS_MAX = 100
    }
}

internal fun tellLargerThanAsked(context: Context, taken: LargerThanAsked) {
    val title = ItemShields.titleOf(taken.item.item)
    val held = pictureHeightName(taken.heldHeight)
    val asked = pictureHeightName(taken.askedHeight)
    val text = context.getString(R.string.home_notice_larger, held, asked, title)
    HomeNotifications(context).problem(title, text)
}

internal fun tellBigForItsSound(context: Context, big: TooBigForItsSound) {
    val title = ItemShields.titleOf(big.item.item)
    val fromHome = big.route == DownloadRoute.FROM_HOME
    val text = context.getString(
        if (fromHome) R.string.download_big_from_home else R.string.download_big_for_its_sound,
        formatBytes(big.bytes),
        formatBytes(big.soundAtMost),
        title,
    )
    HomeNotifications(context).problem(title, text)
}

internal fun tellCutOff(context: Context, title: String) =
    HomeNotifications(context).problem(title, context.getString(R.string.home_notice_cut_off, title))

private fun keyOf(title: String) = NoticeKey(NoticeKind.HOME_NOTICE, title)
