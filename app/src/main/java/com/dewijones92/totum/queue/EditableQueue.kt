package com.dewijones92.totum.queue

import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.data.queue.QueueEdit
import com.dewijones92.totum.data.queue.QueueSnapshot
import com.dewijones92.totum.data.queue.applying
import com.dewijones92.totum.data.queue.rowRemovedFrom
import com.dewijones92.totum.domain.ChosenWay
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.PlayReason

interface EditableQueue {
    val name: String

    fun now(): QueueSnapshot

    fun can(edit: QueueEdit): Boolean

    fun edit(edit: QueueEdit, beforePlaying: (QueueSnapshot) -> Unit = {}): EditedQueue?
}

class EditedQueue internal constructor(
    val edit: QueueEdit,
    val before: QueueSnapshot,
    val after: QueueSnapshot,
    val canGoBack: Boolean = true,
    private val takeBack: () -> Boolean,
) {
    val changed: Boolean get() = before.entries != after.entries || before.currentIndex != after.currentIndex

    fun undo(): Boolean = takeBack()
}

class PhoneQueueEdits(private val queue: PlaybackQueue) : EditableQueue {
    override val name: String = PHONE_QUEUE

    override fun now(): QueueSnapshot = queue.state.value

    override fun can(edit: QueueEdit): Boolean = true

    override fun edit(edit: QueueEdit, beforePlaying: (QueueSnapshot) -> Unit): EditedQueue =
        queue.edit(edit, beforePlaying)
}

fun PlaybackQueue.edit(edit: QueueEdit, beforePlaying: (QueueSnapshot) -> Unit = {}): EditedQueue {
    val before = state.value
    if (edit is QueueEdit.PlayInstead) {
        playInstead(MediaItemId(edit.id))
        return EditedQueue(edit, before, before, canGoBack = false) { false }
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
    return EditedQueue(edit, before, after) { takeBack(edit, before, after) }
}

private fun PlaybackQueue.takeBack(edit: QueueEdit, before: QueueSnapshot, after: QueueSnapshot): Boolean {
    edit.rowRemovedFrom(before)?.let { (at, entry) ->
        restoreAt(at, entry)
        return true
    }
    return putBackUnlessChanged(edit.summary, before, after)
}

internal fun PlaybackQueue.putBackUnlessChanged(summary: String, before: QueueSnapshot, after: QueueSnapshot): Boolean {
    val now = state.value
    if (now.entries != after.entries || now.currentIndex != after.currentIndex || now.anchor != after.anchor) {
        Diag.log("queue", "not undoing \"$summary\": the queue changed after it")
        return false
    }
    reorder("undo $summary") { before }
    Diag.log("queue", "\"$summary\" undone: ${before.entries.size} item(s) back in their old order")
    return true
}

internal const val PHONE_QUEUE = "this phone"
