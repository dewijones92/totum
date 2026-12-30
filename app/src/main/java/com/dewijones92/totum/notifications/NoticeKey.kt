package com.dewijones92.totum.notifications

import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationManager
import android.content.Intent
import androidx.core.app.NotificationManagerCompat
import java.net.URLEncoder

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
    TIMER_GOING("timer-going", 7_900_013),
    TIMER_ENDED("timer-ended", 7_900_014),
    TIMER_ACTION("timer-action", 7_900_015),
    CLOCK_PAGE("clock-page", 7_900_016),
    WOKEN_DEVICE("woken-device", 7_900_017),
    WOKEN_OFF("woken-off", 7_900_018),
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
