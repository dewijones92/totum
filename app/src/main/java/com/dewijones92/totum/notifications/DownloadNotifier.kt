package com.dewijones92.totum.notifications

import android.app.Notification
import android.content.Context
import android.content.pm.PackageManager
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.dewijones92.totum.R
import com.dewijones92.totum.askAgainWhenAScreenShows
import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.data.download.DownloadManager
import com.dewijones92.totum.domain.DownloadFacts
import com.dewijones92.totum.domain.ItemShields
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.titleOf
import com.dewijones92.totum.downloads.DownloadKeepAliveService
import com.dewijones92.totum.downloads.DownloadsRequests
import com.dewijones92.totum.downloads.DownloadsSection
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.launch

/**
 * Renders download progress, completions and failures into the shade.
 *
 * Deliberately thin: every decision about *what* to show lives in the pure
 * [DownloadNoticeTracker]. This class only turns a [DownloadNotice] into notifications,
 * so the logic is JVM-testable and the Android surface stays trivial.
 *
 * Progress is posted on a **low-importance channel** and marked silent — the queue
 * auto-downloads audio, so a download starting is routine and must never buzz. Failures
 * share the channel but are worth seeing, because a silent failure is how you discover
 * mid-commute that nothing was fetched.
 */
internal class DownloadNotifier(
    private val context: Context,
    private val downloads: DownloadManager,
    private val scope: CoroutineScope,
    fromHome: (MediaItemId) -> Boolean = { false },
) {

    private val manager = NotificationManagerCompat.from(context)
    private val children by lazy { RunningDownloadNotifications(context, manager, fromHome, { facts[it] }) { base() } }
    private val tracker = DownloadNoticeTracker()

    @Volatile
    private var facts: Map<MediaItemId, DownloadFacts> = emptyMap()

    fun start(screenShown: StateFlow<Boolean>) {
        scope.launch { downloads.facts().collect { facts = it } }
        scope.launch {
            askAgainWhenAScreenShows(
                screenShown,
                "downloads",
                "the hold that keeps downloads going",
                refused = { DownloadKeepAliveService.refused },
                ask = ::holdAgain,
            )
        }
        scope.launch {
            downloads.events()
                .onEach { event -> render(tracker.onEvent(event)) }
                .collect {}
        }
        Diag.log("downloads", "notifier started")
    }

    private fun render(notice: DownloadNotice) {
        // BEFORE the permission check, deliberately: whether the process stays alive to finish a
        // download has nothing to do with whether it is allowed to draw a notification about it.
        keepAlive(notice.keepsProcessAlive)
        // The permission check is inline, not extracted: lint's dataflow can't see
        // through a helper, and suppressing MissingPermission would hide the real thing
        // it guards against.
        if (ContextCompat.checkSelfPermission(context, android.Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            return
        }
        runCatching {
            ensureChannel()
            if (notice.active.isEmpty()) manager.cancel(PROGRESS_ID) else manager.notify(PROGRESS_ID, progress(notice))
            children.post(notice.running)
            val done = notice.completed.map { it.id }
            if (done.isEmpty()) {
                manager.cancel(DONE_ID)
            } else if (done != lastDone) {
                manager.notify(DONE_ID, completed(notice))
            }
            lastDone = done
            val failedIds = notice.failed.map { it.item.id }
            if (failedIds.isEmpty()) {
                manager.cancel(FAILED_ID)
            } else if (failedIds != lastFailed) {
                manager.notify(FAILED_ID, failed(notice))
            }
            lastFailed = failedIds
        }.onFailure { Diag.warn("downloads", "could not post notification", it) }
    }

    private fun progress(notice: DownloadNotice): Notification {
        val count = notice.active.size
        val lines = notice.running.map { "${ItemShields.titleOf(it.item)} — ${children.percentText(it)}" } +
            listOfNotNull(
                context.resources.getQuantityString(R.plurals.download_waiting_line, notice.waiting, notice.waiting)
                    .takeIf { notice.waiting > 0 },
                context.resources.getQuantityString(R.plurals.download_paused_line, notice.paused, notice.paused)
                    .takeIf { notice.paused > 0 },
            )
        return base()
            .setContentTitle(context.resources.getQuantityString(R.plurals.download_progress_title, count, count))
            .setContentText(lines.firstOrNull() ?: ItemShields.titleOf(notice.active.first()))
            .setStyle(inbox(lines))
            .setProgress(PROGRESS_MAX, notice.percent ?: 0, notice.percent == null)
            .setGroupSummary(true)
            .setContentIntent(DownloadsRequests.pendingIntent(context, DownloadsSection.IN_PROGRESS))
            .addAction(
                android.R.drawable.ic_menu_close_clear_cancel,
                context.getString(R.string.downloads_cancel_all),
                DownloadCancelReceiver.cancelAllIntent(context),
            )
            .addQueueActions(context, notice.active.map { it.id })
            .setOngoing(true)
            .setSilent(true)
            .build()
    }

    private var lastDone: List<MediaItemId> = emptyList()
    private var lastFailed: List<MediaItemId> = emptyList()

    private fun completed(notice: DownloadNotice): Notification {
        val count = notice.completed.size
        return base()
            .setContentTitle(context.resources.getQuantityString(R.plurals.download_done_title, count, count))
            .setContentText(ItemShields.titleOf(notice.completed.last()))
            .setStyle(inbox(notice.completed.map { ItemShields.titleOf(it) }))
            .setContentIntent(DownloadsRequests.pendingIntent(context, DownloadsSection.ON_THE_PHONE))
            .setAutoCancel(true)
            .setSilent(true)
            .build()
    }

    private fun failed(notice: DownloadNotice): Notification {
        val count = notice.failed.size
        return base()
            .setContentTitle(context.resources.getQuantityString(R.plurals.download_failed_title, count, count))
            .setContentText(ItemShields.titleOf(notice.failed.last().item))
            .setStyle(inbox(notice.failed.map { "${ItemShields.titleOf(it.item)} — ${it.reason}" }))
            .setContentIntent(DownloadsRequests.pendingIntent(context, DownloadsSection.FAILED))
            .setAutoCancel(true)
            .build()
    }

    private fun inbox(lines: List<String>) = NotificationCompat.InboxStyle().also { style ->
        lines.takeLast(MAX_LINES).forEach { style.addLine(it) }
    }

    private fun base() = NotificationCompat.Builder(context, CHANNEL_ID)
        .setSmallIcon(android.R.drawable.stat_sys_download)
        .setCategory(NotificationCompat.CATEGORY_PROGRESS)
        .setGroup(GROUP_KEY)

    private fun ensureChannel() = DownloadNotifications.ensureChannel(context)

    /** Whether the process is currently being held open; the service is told only on a change. */
    private var holding = false

    @Synchronized
    private fun holdAgain() {
        if (holding) DownloadKeepAliveService.hold(context, holding = true)
    }

    @Synchronized
    private fun keepAlive(anyRunning: Boolean) {
        if (anyRunning == holding) return
        holding = anyRunning
        DownloadKeepAliveService.hold(context, anyRunning)
    }

    private companion object {
        const val CHANNEL_ID = DownloadNotifications.CHANNEL_ID
        const val GROUP_KEY = "com.dewijones92.totum.DOWNLOADS"
        const val MAX_LINES = 5
        const val PROGRESS_MAX = 100

        // PROGRESS_ID is the group summary and is shared with the keep-alive service, which adopts
        // this very notification as its own; each running download has its own child (see the
        // tracker's note on why only the running ones).
        const val PROGRESS_ID = DownloadNotifications.PROGRESS_ID
        const val DONE_ID = 201
        const val FAILED_ID = 202
    }
}
