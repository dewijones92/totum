package com.dewijones92.totum.ui.queue

import android.content.Context
import android.widget.Toast
import androidx.compose.material3.SnackbarDuration
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import com.dewijones92.totum.R
import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.data.home.HomePiCall
import com.dewijones92.totum.data.queue.QueueEdit
import com.dewijones92.totum.data.queue.QueueEntry
import com.dewijones92.totum.data.queue.QueueSnapshot
import com.dewijones92.totum.data.queue.drawingAShuffle
import com.dewijones92.totum.data.queue.placeId
import com.dewijones92.totum.data.queue.sortedAfterCurrent
import com.dewijones92.totum.data.queue.toMixIn
import com.dewijones92.totum.data.queue.togetherTitle
import com.dewijones92.totum.domain.ItemShields
import com.dewijones92.totum.domain.MediaItem
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.titleOf
import com.dewijones92.totum.queue.EditableQueue
import com.dewijones92.totum.queue.EditedQueue
import com.dewijones92.totum.ui.common.MediaSort
import com.dewijones92.totum.ui.common.SnackbarOffers

@Stable
internal class QueueChanges(
    val queue: EditableQueue,
    private val offers: SnackbarOffers?,
    private val context: Context,
) {
    fun make(edit: QueueEdit, beforePlaying: (QueueSnapshot) -> Unit = {}): EditedQueue? {
        val allowed = queue.can(edit)
        val edited = if (allowed) queue.edit(edit, beforePlaying) else null
        if (edited == null) {
            Diag.log("queue", "dewidebug ${edit.summary} not made on ${queue.name} [the home server takes it=$allowed]")
            if (!allowed) say(HomePiCall.NEEDS_UPDATING)
        }
        return edited
    }

    fun shuffle(edit: (seed: Long) -> QueueEdit, beforePlaying: (QueueSnapshot) -> Unit = {}): EditedQueue? {
        val drawn = queue.now().drawingAShuffle(queue.name, edit = edit)
        Diag.log("queue", "dewidebug ${drawn.edit.summary} on ${queue.name}: seed drawn ${drawn.draws} time(s)")
        return make(drawn.edit, beforePlaying)
    }

    fun send(edit: QueueEdit) {
        make(edit)
    }

    fun remove(id: MediaItemId) {
        val edited = make(QueueEdit.Remove(listOf(id.value))) ?: return
        if (!edited.changed) {
            Diag.log("queue", "dewidebug remove ${id.value}: it had already left ${queue.name}, so no undo is offered")
            return
        }
        offerUndo(edited, context.getString(R.string.queue_removed), SnackbarDuration.Short)
    }

    fun sort(order: MediaSort, groupId: String?) {
        if (order == MediaSort.AS_LISTED) return
        val sorted = queue.now().sortedAfterCurrent(order.ofEntries()) { groupId == null || it?.id == groupId }
        Diag.log("queue", "sort ${groupId ?: "up next, within each group"} by $order on ${queue.name}")
        val edited = make(QueueEdit.SetOrder(sorted.ids())) ?: return
        offerUndo(edited, context.getString(R.string.queue_sorted, context.getString(order.labelRes)))
    }

    fun putInOrder(picks: OrderPicks) {
        val edited = picks.done { make(it) } ?: return
        val placed = (edited.edit as QueueEdit.InOrder).ids.count { it != edited.before.placeId?.value }
        if (placed == 0) return say(context.getString(R.string.queue_in_order_nothing))
        offerUndo(edited, context.resources.getQuantityString(R.plurals.queue_in_order_done, placed, placed))
    }

    fun putPlayingAfter(anchor: MediaItem) {
        val edited = make(QueueEdit.CurrentAfter(anchor.id.value)) ?: return
        if (!edited.changed) return say(context.getString(R.string.queue_playing_after_refused))
        offerUndo(edited, context.getString(R.string.queue_playing_after_done, ItemShields.titleOf(anchor)))
    }

    fun shuffleTogether(ids: List<MediaItemId>, fallbackTitle: String) {
        val chosen = queue.now().toMixIn(ids.toSet())
        Diag.log("queue", "shuffle together: ${chosen.size} item(s) still to play of ${ids.size} ticked")
        if (chosen.size < 2) return
        val groupId = "$TOGETHER_PREFIX${System.currentTimeMillis()}"
        val title = chosen.togetherTitle(fallbackTitle)
        shuffle({ seed -> QueueEdit.ShuffleTogether(chosen.map { it.item.item.id.value }, groupId, title, seed) })
    }

    fun say(text: String) {
        if (offers == null) toast(text) else offers.offer(text, null, "queue")
    }

    private fun offerUndo(edited: EditedQueue, message: String, stays: SnackbarDuration = SnackbarDuration.Long) {
        if (offers == null) {
            Diag.log("queue", "dewidebug ${edited.edit.summary}: no snackbar here, so there is no undo")
            return toast(message)
        }
        if (!edited.canGoBack) {
            Diag.log("queue", "dewidebug ${edited.edit.summary} on ${queue.name}: it cannot go back, so no undo")
            return say(message)
        }
        offers.offer(message, context.getString(R.string.queue_undo), "queue", stays) {
            Diag.log("queue", "dewidebug ${edited.edit.summary} on ${queue.name}: undo asked")
            if (!edited.undo()) say(context.getString(R.string.queue_undo_refused))
        }
    }

    private fun toast(text: String) = Toast.makeText(context, text, Toast.LENGTH_LONG).show()
}

internal fun OrderPicks.done(make: (QueueEdit) -> EditedQueue?): EditedQueue? {
    val ids = finish()
    if (ids.isEmpty()) {
        Diag.log("queue", "dewidebug put in order on $queueName: Done with nothing numbered, the queue is unchanged")
        return null
    }
    return make(QueueEdit.InOrder(ids))
}

@Composable
internal fun rememberQueueChanges(queue: EditableQueue, offers: SnackbarOffers?): QueueChanges {
    val context = LocalContext.current
    return remember(queue, offers, context) { QueueChanges(queue, offers, context) }
}

private fun QueueSnapshot.ids(): List<String> = entries.map { it.item.item.id.value }

private fun MediaSort.ofEntries(): (List<QueueEntry>) -> List<QueueEntry> =
    { list -> sortedBy(list, added = { it.addedAt?.toEpochMilli() }) { it.item.item } }

private const val TOGETHER_PREFIX = "together:"
