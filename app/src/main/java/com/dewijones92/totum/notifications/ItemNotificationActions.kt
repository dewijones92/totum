package com.dewijones92.totum.notifications

import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.data.moments.MomentSaved
import com.dewijones92.totum.data.moments.Moments
import com.dewijones92.totum.domain.MediaItem
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.toPlayableOrNull
import com.dewijones92.totum.downloads.DownloadChooser
import com.dewijones92.totum.playback.ItemAction
import com.dewijones92.totum.queue.PlaybackQueue

sealed interface ItemActionReply {
    data class PlayingNext(val items: List<MediaItem>) : ItemActionReply
    data class Added(val items: List<MediaItem>) : ItemActionReply
    data class NotQueued(val items: List<MediaItem>) : ItemActionReply
    data class Downloading(val items: List<MediaItem>) : ItemActionReply
    data class MomentSaved(val item: MediaItem, val label: String) : ItemActionReply
    data class MomentAlreadyHeld(val item: MediaItem, val label: String) : ItemActionReply
    data object NothingFound : ItemActionReply
}

/**
 * What a notification button does to the item or items its notification is about.
 *
 * One place for the playback notification and for every notification about downloads: the queue
 * actions go through [PlaybackQueue] exactly as a row's menu does (so the remembered "play on"
 * device and the play-next chain apply), the download goes through [DownloadChooser] without its
 * dialog, and the moment goes to [Moments]. [reply] tells the caller what happened so it can say so.
 */
class ItemNotificationActions(
    private val queue: PlaybackQueue,
    private val downloads: DownloadChooser,
    private val moments: Moments,
    private val find: suspend (List<MediaItemId>) -> List<MediaItem>,
    private val momentLabel: (Long) -> String,
    private val reply: (ItemActionReply) -> Unit,
) {
    suspend fun perform(action: ItemAction, ids: List<MediaItemId>, positionMs: Long, from: String): ItemActionReply {
        val items = find(ids)
        Diag.log(
            TAG,
            "dewidebug $action from $from: asked about ${ids.size} item(s), found ${items.size} " +
                "[ids=${ids.joinToString { it.value }} positionMs=$positionMs]",
        )
        val result = if (items.isEmpty()) {
            Diag.log(TAG, "dewidebug $action from $from: none of the items could be found, so nothing was done")
            ItemActionReply.NothingFound
        } else {
            when (action) {
                ItemAction.PLAY_NEXT -> queueIt(items, next = true, from)
                ItemAction.ADD_TO_QUEUE -> queueIt(items, next = false, from)
                ItemAction.DOWNLOAD -> {
                    downloads.requestWithoutAsking(items, from)
                    ItemActionReply.Downloading(items)
                }
                ItemAction.SAVE_MOMENT -> saveMoment(items.first(), positionMs, from)
            }
        }
        reply(result)
        return result
    }

    private fun queueIt(items: List<MediaItem>, next: Boolean, from: String): ItemActionReply {
        val playable = items.mapNotNull { it.toPlayableOrNull() }
        val what = if (next) "play next" else "add to the queue"
        if (playable.size != items.size) {
            Diag.log(TAG, "dewidebug $what from $from: ${items.size - playable.size} of ${items.size} not playable")
        }
        val queued = when {
            playable.isEmpty() -> false
            playable.size == 1 -> if (next) queue.playNext(playable.single()) else queue.enqueue(playable.single())
            else -> {
                if (next) queue.playNextAll(playable) else queue.enqueueAll(playable)
                true
            }
        }
        Diag.log(TAG, "dewidebug $what from $from: ${playable.size} item(s) offered to the queue, taken=$queued")
        return when {
            !queued -> ItemActionReply.NotQueued(items)
            next -> ItemActionReply.PlayingNext(items)
            else -> ItemActionReply.Added(items)
        }
    }

    private fun saveMoment(item: MediaItem, positionMs: Long, from: String): ItemActionReply {
        val label = momentLabel(positionMs)
        return when (val saved = moments.save(item, positionMs, label, from)) {
            is MomentSaved.Added -> ItemActionReply.MomentSaved(item, saved.moment.label)
            is MomentSaved.AlreadyHeld -> ItemActionReply.MomentAlreadyHeld(item, saved.moment.label)
        }
    }

    private companion object {
        const val TAG = "item-actions"
    }
}
