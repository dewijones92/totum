package com.dewijones92.totum.ui.queue

import com.dewijones92.totum.data.home.HomeAnswer
import com.dewijones92.totum.data.home.TargetsApi
import com.dewijones92.totum.data.queue.QueueEdit
import com.dewijones92.totum.data.queue.QueueSnapshot
import com.dewijones92.totum.data.queue.applying
import com.dewijones92.totum.data.queue.orderedBy
import com.dewijones92.totum.data.targets.TargetAction
import com.dewijones92.totum.data.targets.TargetControl
import com.dewijones92.totum.data.targets.TargetQueueRequest
import com.dewijones92.totum.data.targets.TargetState
import com.dewijones92.totum.data.targets.TargetsAnswer
import com.dewijones92.totum.data.targets.toSnapshot
import com.dewijones92.totum.data.targets.toTargetEntries
import com.dewijones92.totum.domain.MediaItemId
import java.util.concurrent.CopyOnWriteArrayList

internal class EditingPi(
    @Volatile var deck: TargetState,
    private val version: Int = QueueEdit.VERSION,
) : TargetsApi {
    val controls = CopyOnWriteArrayList<TargetControl>()
    private var undoable: TargetState? = null

    val ids: List<String> get() = deck.entries.map { it.item.itemId }
    val playing: String? get() = deck.current?.item?.itemId

    override suspend fun targets() = HomeAnswer.Ok(TargetsAnswer(listOf(deck), queueEdits = version))

    override suspend fun queue(id: String, request: TargetQueueRequest): HomeAnswer<TargetState> =
        HomeAnswer.No("unused")

    override suspend fun control(id: String, control: TargetControl): HomeAnswer<TargetState> {
        controls += control
        val before = deck
        val after = when (control.action) {
            TargetAction.EDIT -> before.showing(before.toSnapshot().applying(control.edit!!, id), control.edit!!)
            TargetAction.UNDO -> undoable!!
            TargetAction.RESTORE_ORDER ->
                before.showing(before.toSnapshot().orderedBy(control.itemIds.orEmpty().map(::MediaItemId)))
            else -> before
        }
        undoable = before
        deck = after.copy(revision = before.revision + 1)
        return HomeAnswer.Ok(deck)
    }

    private fun TargetState.showing(queue: QueueSnapshot, edit: QueueEdit? = null): TargetState {
        val starts = edit?.starts(queue)
        val at = if (starts == null) queue.currentIndex else queue.entries.indexOfFirst { it.item.item.id == starts }
        return copy(entries = queue.toTargetEntries(), at = at, anchor = queue.anchor?.value)
    }
}
