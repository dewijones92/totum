package com.dewijones92.totum.notifications

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.dewijones92.totum.TotumApplication
import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.downloads.CancelScope
import kotlinx.coroutines.launch

class DownloadCancelReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val container = (context.applicationContext as TotumApplication).container
        when (val action = intent.action) {
            CANCEL -> {
                val ids = intent.getStringArrayExtra(EXTRA_IDS).orEmpty().map(::MediaItemId)
                container.downloadCancel.cancel(ids, "a notification's Cancel")
            }
            CANCEL_ALL -> {
                val pending = goAsync()
                container.applicationScope.launch {
                    try {
                        container.downloadCancel.cancelEverything(
                            "a notification's Cancel all",
                            CancelScope.PHONE_ONLY,
                        )
                    } finally {
                        pending.finish()
                    }
                }
            }
            else -> Diag.warn("download", "dewidebug the cancel receiver ignored an unknown action: $action")
        }
    }

    companion object {
        private const val CANCEL = "com.dewijones92.totum.DOWNLOAD_CANCEL"
        private const val CANCEL_ALL = "com.dewijones92.totum.DOWNLOAD_CANCEL_ALL"
        private const val EXTRA_IDS = "ids"
        private const val CANCEL_ALL_REQUEST = 3

        fun cancelIntent(context: Context, id: MediaItemId): PendingIntent = broadcast(
            context,
            CANCEL,
            requestCode = REQUEST_BASE + (id.value.hashCode() and REQUEST_SPREAD),
        ) { it.putExtra(EXTRA_IDS, arrayOf(id.value)) }

        fun cancelAllIntent(context: Context): PendingIntent =
            broadcast(context, CANCEL_ALL, requestCode = CANCEL_ALL_REQUEST) { }

        private const val REQUEST_BASE = 100
        private const val REQUEST_SPREAD = 0xFFFF

        private fun broadcast(
            context: Context,
            action: String,
            requestCode: Int,
            extras: (Intent) -> Unit,
        ): PendingIntent = PendingIntent.getBroadcast(
            context,
            requestCode,
            Intent(context, DownloadCancelReceiver::class.java).setAction(action).also(extras),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
    }
}
