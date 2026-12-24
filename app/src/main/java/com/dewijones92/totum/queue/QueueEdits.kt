package com.dewijones92.totum.queue

import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.data.queue.QueueEdit
import com.dewijones92.totum.data.queue.QueueSnapshot
import com.dewijones92.totum.data.queue.applying
import com.dewijones92.totum.domain.ChosenWay
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.PlayReason

class QueueEdited internal constructor(
    val before: QueueSnapshot,
    val after: QueueSnapshot,
    internal val what: String,
) {
    val changed: Boolean get() = before.entries != after.entries || before.currentIndex != after.currentIndex
}

class SortUndo internal constructor(
    internal val before: QueueSnapshot,
    internal val after: QueueSnapshot,
    internal val what: String = "sort",
)

fun PlaybackQueue.edit(edit: QueueEdit, beforePlaying: (QueueSnapshot) -> Unit = {}): QueueEdited {
    val before = state.value
    if (edit is QueueEdit.PlayInstead) {
        playInstead(MediaItemId(edit.id))
        return QueueEdited(before, before, edit.summary)
    }
    reorder(edit.summary) { it.applying(edit, PHONE_QUEUE) }
    val after = state.value
    beforePlaying(after)
    edit.starts(after)?.let { id ->
        val at = after.entries.indexOfFirst { it.item.item.id == id }
        jumpTo(at, reason = PlayReason.Chosen(ChosenWay.SHUFFLE), expected = id)
    }
    val moved = before.entries.indices.count { before.entries[it] != after.entries.getOrNull(it) }
    Diag.log("queue", "${edit.summary}: $moved of ${after.entries.size} entries changed place")
    return QueueEdited(before, after, edit.summary)
}

fun PlaybackQueue.undo(edited: QueueEdited): Boolean {
    val now = state.value
    val moved = now.currentIndex != edited.after.currentIndex || now.anchor != edited.after.anchor
    if (now.entries != edited.after.entries || moved) {
        Diag.log("queue", "not undoing \"${edited.what}\": the queue changed after it")
        return false
    }
    reorder("undo ${edited.what}") { edited.before }
    Diag.log("queue", "\"${edited.what}\" undone: ${edited.before.entries.size} item(s) back in their old order")
    return true
}

internal const val PHONE_QUEUE = "this phone"
