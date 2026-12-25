package com.dewijones92.totum.notifications

import android.app.Notification
import android.content.Context
import android.service.notification.StatusBarNotification
import androidx.core.app.NotificationManagerCompat
import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.downloads.home.HomeNotifications

internal data class PostedNotice(
    val tag: String?,
    val id: Int,
    val channelId: String?,
    val ongoing: Boolean,
    val postedAtMs: Long,
) {
    constructor(shown: StatusBarNotification) : this(
        shown.tag,
        shown.id,
        shown.notification.channelId,
        shown.notification.flags and Notification.FLAG_ONGOING_EVENT != 0,
        shown.postTime,
    )

    val copyBeingSent: String?
        get() = tag?.takeIf { id == NoticeKind.HOME_NOTICE.code }?.removePrefix("${NoticeKind.HOME_NOTICE.slug}:")

    fun isLeftOver(startedAtMs: Long): Boolean =
        ongoing && channelId == DownloadNotifications.CHANNEL_ID && postedAtMs < startedAtMs
}

internal fun endWhatTheLastRunLeftGoing(context: Context, startedAtMs: Long) {
    val manager = NotificationManagerCompat.from(context)
    val leftOver = runCatching {
        manager.activeNotifications.map { PostedNotice(it) }.filter { it.isLeftOver(startedAtMs) }
    }.getOrElse {
        Diag.warn("notices", "dewidebug could not look for progress notices the last run left behind", it)
        return
    }
    leftOver.forEach { notice ->
        val copy = notice.copyBeingSent
        if (copy != null) HomeNotifications(context).cutOff(copy) else manager.cancel(notice.tag, notice.id)
    }
    Diag.log(
        "notices",
        "dewidebug the last run left ${leftOver.size} progress notice(s) that nothing was moving any more " +
            "[ids=${leftOver.map { it.id }}, copies to the Pi cut off=${leftOver.count { it.copyBeingSent != null }}]",
    )
}
