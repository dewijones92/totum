package com.dewijones92.totum.ui.importexport

import android.content.Context
import androidx.compose.material3.SnackbarDuration
import com.dewijones92.totum.R
import com.dewijones92.totum.backup.BackupService
import com.dewijones92.totum.queue.QueueRestored
import com.dewijones92.totum.ui.common.SnackbarOffers

internal fun Context.restored(done: BackupService.RestoreSummary): String = listOfNotNull(
    getString(
        R.string.backup_restored,
        done.subscriptions,
        done.playlists,
        done.progressEntries,
        done.keptNewer,
    ),
    when (val queue = done.queue) {
        null -> null
        is QueueRestored.Now -> queueNow(queue.size)
        is QueueRestored.AfterARestart -> getString(R.string.backup_queue_after_restart)
    },
).joinToString("\n")

private fun Context.queueNow(size: Int): String =
    resources.getQuantityString(R.plurals.backup_queue_now, size, size)

internal fun SnackbarOffers.offerOldQueueBack(context: Context, restored: QueueRestored.Now) =
    offer(
        context.queueNow(restored.size),
        context.getString(R.string.queue_undo),
        "queue",
        SnackbarDuration.Long,
    ) {
        if (!restored.undo()) offer(context.getString(R.string.queue_undo_refused), null, "queue")
    }
