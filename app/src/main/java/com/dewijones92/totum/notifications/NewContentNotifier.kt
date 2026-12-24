package com.dewijones92.totum.notifications

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import androidx.core.app.NotificationChannelCompat
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.dewijones92.totum.MainActivity
import com.dewijones92.totum.R
import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.data.content.SourceUpdate
import com.dewijones92.totum.domain.MediaSource
import com.dewijones92.totum.live.LiveNoticeLabels
import com.dewijones92.totum.settings.AppPreferences

/**
 * Posts the "new content" notification for whatever the background refresh
 * found. One notification per source (so several feeds updating don't collapse
 * into a single opaque line), grouped under a summary. Both pillars flow
 * through here unchanged — a [SourceUpdate] is a [SourceUpdate].
 */
public class NewContentNotifier(
    private val context: Context,
    private val settings: () -> AppPreferences.Settings,
    private val labels: LiveNoticeLabels,
) {

    private val manager = NotificationManagerCompat.from(context)

    /**
     * Posts a notification per source plus a group summary. Returns whether the
     * notifications were actually delivered — false when the runtime permission
     * isn't granted or the post fails — so the caller only advances its
     * seen-state on a real delivery (else the items are found again next run).
     */
    public fun notify(found: List<SourceUpdate>): Boolean {
        val updates = found.wanted(settings())
        if (updates.isEmpty()) return true
        if (ContextCompat.checkSelfPermission(context, android.Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            return false
        }
        return runCatching {
            ensureChannel()
            val showing = showing()
            val now = updates.associate { update ->
                val key = keyOf(update.source)
                val before = showing[key.tag]
                val notice = before.with(update.items.map { FoundLine(it.id.value, labels.titled(it)) })
                manager.post(key, sourceNotification(update.source, notice))
                Diag.log(
                    "content",
                    "dewidebug notice for ${update.source.id.value}: ${update.items.size} found, " +
                        "${before?.count ?: 0} still unread from before, so it says ${notice.count}",
                )
                key.tag to notice
            }
            manager.notify(SUMMARY_ID, summaryNotification((showing + now).values.sumOf { it.count }))
        }.onFailure { Diag.warn("content", "dewidebug the new-content notices could not be posted", it) }.isSuccess
    }

    private fun showing(): Map<String, NewContentNotice> = manager.activeNotifications
        .filter { it.id == NoticeKind.NEW_CONTENT.code }
        .mapNotNull { active ->
            val tag = active.tag ?: return@mapNotNull null
            NewContentNotice.from(active.notification.extras)?.let { tag to it }
        }
        .toMap()

    private fun sourceNotification(source: MediaSource, notice: NewContentNotice) =
        baseBuilder()
            .setContentTitle(source.title)
            .setContentText(
                context.resources.getQuantityString(
                    R.plurals.new_content_source_text,
                    notice.count,
                    notice.count,
                ),
            )
            .setStyle(NotificationCompat.InboxStyle().also { style -> notice.lines.forEach(style::addLine) })
            .addExtras(notice.toExtras())
            .setGroup(GROUP_KEY)
            .build()

    private fun summaryNotification(total: Int): android.app.Notification =
        baseBuilder()
            .setContentTitle(context.getString(R.string.new_content_title))
            .setContentText(
                context.resources.getQuantityString(R.plurals.new_content_summary_text, total, total),
            )
            .setGroup(GROUP_KEY)
            .setGroupSummary(true)
            .build()

    private fun baseBuilder() =
        NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_new_content)
            .setContentIntent(openApp())
            .setAutoCancel(true)
            .setCategory(NotificationCompat.CATEGORY_SOCIAL)

    private fun openApp(): PendingIntent {
        val intent = Intent(context, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        return PendingIntent.getActivity(
            context,
            0,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    private fun ensureChannel() {
        manager.createNotificationChannel(
            NotificationChannelCompat.Builder(CHANNEL_ID, NotificationManagerCompat.IMPORTANCE_DEFAULT)
                .setName(context.getString(R.string.new_content_channel_name))
                .setDescription(context.getString(R.string.new_content_channel_description))
                .build(),
        )
    }

    internal companion object {
        const val SUMMARY_ID = 1
        private const val CHANNEL_ID = "new_content"
        private const val GROUP_KEY = "com.dewijones92.totum.NEW_CONTENT"

        fun keyOf(source: MediaSource) = NoticeKey(NoticeKind.NEW_CONTENT, source.id.value)
    }
}

internal fun List<SourceUpdate>.wanted(settings: AppPreferences.Settings): List<SourceUpdate> = filter { update ->
    when (update.source) {
        is MediaSource.VideoChannel -> settings.youTubeUploadAlerts
        is MediaSource.PodcastFeed -> settings.podcastEpisodeAlerts
    }
}.also { kept ->
    if (kept.size != size) {
        Diag.log(
            "content",
            "${size - kept.size} source(s) not notified: alerts off " +
                "(youTube=${settings.youTubeUploadAlerts} podcasts=${settings.podcastEpisodeAlerts})",
        )
    }
}
