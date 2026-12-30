package com.dewijones92.totum.notifications

import android.content.Context
import android.content.Intent
import android.provider.Settings
import androidx.core.app.NotificationManagerCompat
import com.dewijones92.totum.common.Diag

/** Why Android shows none of the notifications that a switch of ours says are on. */
enum class NoticeRefusal {
    /** Totum may not show any. */
    ALL_OF_THEM,

    /** This one kind is switched off in Android's own settings. */
    THIS_KIND,
}

internal fun noticeRefusal(appMayNotify: Boolean, importance: Int?): NoticeRefusal? = when {
    !appMayNotify -> NoticeRefusal.ALL_OF_THEM
    importance == NotificationManagerCompat.IMPORTANCE_NONE -> NoticeRefusal.THIS_KIND
    else -> null
}

/** Null where Android would show it. A kind that was never posted has no channel yet, and nothing against it. */
internal fun Context.noticeRefusal(channelId: String): NoticeRefusal? {
    val manager = NotificationManagerCompat.from(this)
    val importance = manager.getNotificationChannelCompat(channelId)?.importance
    return noticeRefusal(manager.areNotificationsEnabled(), importance).also {
        Diag.log("notify", "$channelId notifications: ${it ?: "Android lets them through"} [importance=$importance]")
    }
}

internal fun Context.openNoticeKind(channelId: String) = startActivity(
    Intent(Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS)
        .putExtra(Settings.EXTRA_APP_PACKAGE, packageName)
        .putExtra(Settings.EXTRA_CHANNEL_ID, channelId),
)
