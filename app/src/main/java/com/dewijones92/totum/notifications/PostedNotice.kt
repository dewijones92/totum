package com.dewijones92.totum.notifications

import android.app.Notification
import android.service.notification.StatusBarNotification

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
