package com.dewijones92.totum.playback

import android.content.Context
import android.os.Bundle
import androidx.annotation.OptIn
import androidx.core.os.bundleOf
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.CommandButton
import androidx.media3.session.MediaSession
import androidx.media3.session.SessionCommand
import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.domain.MediaItemId

public enum class ItemAction(internal val command: String) {
    SAVE_MOMENT(ACTION_ITEM_SAVE_MOMENT),
    ADD_TO_QUEUE(ACTION_ITEM_ADD_TO_QUEUE),
    PLAY_NEXT(ACTION_ITEM_PLAY_NEXT),
    DOWNLOAD(ACTION_ITEM_DOWNLOAD),
}

public data class ItemActionRequest(
    val action: ItemAction,
    val itemId: MediaItemId,
    val positionMs: Long,
    val from: String,
)

internal class ItemActionButtons(private val context: Context) {

    fun handles(action: String): Boolean = ItemAction.entries.any { it.command == action }

    @OptIn(UnstableApi::class)
    fun onCommand(session: MediaSession, from: MediaSession.ControllerInfo, action: String) {
        val chosen = ItemAction.entries.firstOrNull { it.command == action } ?: return
        val itemId = session.player.currentMediaItem?.mediaId
        val positionMs = session.player.currentPosition
        if (itemId == null) {
            Diag.log(TAG, "dewidebug $chosen tapped in the notification but the session holds no item; nothing to do")
            return
        }
        val apps = session.connectedControllers.filter {
            it.packageName == context.packageName && !session.isMediaNotificationController(it) && it != from
        }
        Diag.log(
            TAG,
            "dewidebug $chosen tapped in the notification for $itemId at ${positionMs}ms; " +
                "telling ${apps.size} app controller(s)",
        )
        apps.forEach {
            session.sendCustomCommand(
                it,
                SessionCommand(ACTION_ITEM_ACTION_REQUEST, Bundle.EMPTY),
                bundleOf(
                    EXTRA_ITEM_ACTION to chosen.name,
                    EXTRA_ITEM_ACTION_ID to itemId,
                    EXTRA_ITEM_ACTION_POSITION to positionMs,
                ),
            )
        }
    }

    @OptIn(UnstableApi::class)
    fun buttons(): List<CommandButton> = listOf(
        button(ItemAction.SAVE_MOMENT, CommandButton.ICON_BOOKMARK_UNFILLED, null, R.string.playback_item_save_moment),
        button(ItemAction.ADD_TO_QUEUE, CommandButton.ICON_QUEUE_ADD, null, R.string.playback_item_add_to_queue),
        button(ItemAction.PLAY_NEXT, CommandButton.ICON_QUEUE_NEXT, null, R.string.playback_item_play_next),
        button(
            ItemAction.DOWNLOAD,
            CommandButton.ICON_UNDEFINED,
            R.drawable.ic_item_download,
            R.string.playback_item_download
        ),
    )

    @OptIn(UnstableApi::class)
    private fun button(action: ItemAction, icon: Int, customIcon: Int?, name: Int): CommandButton =
        CommandButton.Builder(icon)
            .apply { customIcon?.let { setCustomIconResId(it) } }
            .setDisplayName(context.getString(name))
            .setSessionCommand(SessionCommand(action.command, Bundle.EMPTY))
            .setSlots(CommandButton.SLOT_OVERFLOW)
            .build()

    private companion object {
        const val TAG = "item-actions"
    }
}

internal const val ACTION_ITEM_SAVE_MOMENT: String = "com.dewijones92.totum.ITEM_SAVE_MOMENT"
internal const val ACTION_ITEM_ADD_TO_QUEUE: String = "com.dewijones92.totum.ITEM_ADD_TO_QUEUE"
internal const val ACTION_ITEM_PLAY_NEXT: String = "com.dewijones92.totum.ITEM_PLAY_NEXT"
internal const val ACTION_ITEM_DOWNLOAD: String = "com.dewijones92.totum.ITEM_DOWNLOAD"
internal const val ACTION_ITEM_ACTION_REQUEST: String = "com.dewijones92.totum.ITEM_ACTION_REQUEST"
internal const val EXTRA_ITEM_ACTION: String = "item_action"
internal const val EXTRA_ITEM_ACTION_ID: String = "item_action_id"
internal const val EXTRA_ITEM_ACTION_POSITION: String = "item_action_position_ms"
