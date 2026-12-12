package com.dewijones92.totum.notifications

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import com.dewijones92.totum.R
import com.dewijones92.totum.TotumApplication
import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.playback.ItemAction
import kotlinx.coroutines.launch

class ItemActionReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val container = (context.applicationContext as TotumApplication).container
        val named = intent.getStringExtra(EXTRA_ACTION)
        val action = ItemAction.entries.firstOrNull { it.name == named }
        if (action == null) {
            Diag.warn(TAG, "dewidebug the item-action receiver ignored an unknown action: ${intent.action}")
            return
        }
        val ids = intent.getStringArrayExtra(EXTRA_IDS).orEmpty().map(::MediaItemId)
        val pending = goAsync()
        container.applicationScope.launch {
            try {
                container.itemNotificationActions.perform(action, ids, 0, "a notification button")
            } finally {
                pending.finish()
            }
        }
    }

    companion object {
        private const val TAG = "item-actions"
        private const val EXTRA_ACTION = "item_action"
        private const val EXTRA_IDS = "ids"

        fun intent(context: Context, action: ItemAction, ids: List<MediaItemId>): PendingIntent {
            val values = ids.map { it.value }.toTypedArray()
            val key = NoticeKey.of(NoticeKind.ITEM_ACTION, values.asList())
            val intent = Intent(context, ItemActionReceiver::class.java)
                .setAction("com.dewijones92.totum.ITEM_ACTION_${action.name}")
                .putExtra(EXTRA_ACTION, action.name)
                .putExtra(EXTRA_IDS, values)
            return PendingIntent.getBroadcast(
                context,
                key.kind.code,
                key.identify(intent),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )
        }
    }
}

internal fun NotificationCompat.Builder.addQueueActions(
    context: Context,
    ids: List<MediaItemId>,
): NotificationCompat.Builder {
    if (ids.isEmpty()) return this
    return addAction(
        android.R.drawable.ic_media_next,
        context.getString(R.string.item_action_play_next),
        ItemActionReceiver.intent(context, ItemAction.PLAY_NEXT, ids),
    ).addAction(
        android.R.drawable.ic_menu_add,
        context.getString(R.string.item_action_add_to_queue),
        ItemActionReceiver.intent(context, ItemAction.ADD_TO_QUEUE, ids),
    )
}
