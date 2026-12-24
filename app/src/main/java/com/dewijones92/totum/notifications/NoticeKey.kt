package com.dewijones92.totum.notifications

import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationManager
import android.content.Intent
import androidx.core.app.NotificationManagerCompat
import com.dewijones92.totum.common.Diag
import java.net.URLEncoder
import java.util.concurrent.atomic.AtomicBoolean

@Suppress("MagicNumber")
internal enum class NoticeKind(val slug: String, val code: Int) {
    DOWNLOAD_CANCEL("download-cancel", 7_900_001),
    DOWNLOAD_RUNNING("download-running", 7_900_002),
    HOME_NOTICE("home-notice", 7_900_003),
    GROUP_NEWS("group-news", 7_900_004),
    LIVE_NOW("live-now", 7_900_005),
    ITEM_ACTION("item-action", 7_900_006),
    ALARM_ACTION("alarm-action", 7_900_007),
    ALARM_RING("alarm-ring", 7_900_008),
    ALARM_QUESTION("alarm-question", 7_900_009),
    ALARM_REMINDER("alarm-reminder", 7_900_010),
    ALARM_SET("alarm-set", 7_900_011),
    NEW_CONTENT("new-content", 7_900_012),
}

internal data class NoticeKey(val kind: NoticeKind, val key: String) {
    val tag: String get() = "${kind.slug}:$key"

    val id: Int get() = kind.code

    val identity: String get() = "$SCHEME://${kind.slug}/${encode(key)}"

    fun identify(intent: Intent): Intent = intent.setIdentifier(identity)

    companion object {
        private const val SCHEME = "totum-notice"
        private const val LIST_SEPARATOR = "|"

        fun of(kind: NoticeKind, keys: List<String>) = NoticeKey(
            kind,
            keys.joinToString(LIST_SEPARATOR, transform = ::encode)
        )

        private fun encode(text: String): String = URLEncoder.encode(text, Charsets.UTF_8.name())
    }
}

@SuppressLint("MissingPermission")
internal fun NotificationManagerCompat.post(key: NoticeKey, notification: Notification) =
    notify(key.tag, key.id, notification)

internal fun NotificationManagerCompat.clear(key: NoticeKey) = cancel(key.tag, key.id)

internal fun NotificationManager.post(key: NoticeKey, notification: Notification) =
    notify(key.tag, key.id, notification)

internal fun NotificationManager.clear(key: NoticeKey) = cancel(key.tag, key.id)

internal object LegacyNotices {
    const val CHILD_BASE = 3_000
    const val HOME_BASE = 7_700_000
    private const val SPREAD = 0xFFFF
    private val swept = AtomicBoolean(false)

    fun isStuck(tag: String?, id: Int, channelId: String?, ongoing: Boolean, downloadsChannel: String): Boolean =
        tag == null && ongoing && channelId == downloadsChannel &&
            (id in CHILD_BASE..CHILD_BASE + SPREAD || id in HOME_BASE..HOME_BASE + SPREAD)

    fun sweepOnce(manager: NotificationManagerCompat) {
        if (!swept.compareAndSet(false, true)) return
        val stuck = runCatching {
            manager.activeNotifications.filter {
                isStuck(
                    it.tag,
                    it.id,
                    it.notification.channelId,
                    it.notification.flags and Notification.FLAG_ONGOING_EVENT != 0,
                    DownloadNotifications.CHANNEL_ID,
                )
            }
        }.getOrElse {
            Diag.warn("notices", "dewidebug could not look for running-download notices from before the update", it)
            return
        }
        stuck.forEach { manager.cancel(it.id) }
        Diag.log(
            "notices",
            "dewidebug cleared ${stuck.size} ongoing download notice(s) posted under the old numbering " +
                "[ids=${stuck.map { it.id }}]; they are tagged now so two items can never share one",
        )
    }
}
