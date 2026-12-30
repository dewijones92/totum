package com.dewijones92.totum.targets.wake

import com.dewijones92.totum.data.backup.titleOf
import com.dewijones92.totum.data.home.HomeAnswer
import com.dewijones92.totum.data.queue.QueueEdit
import com.dewijones92.totum.data.targets.TargetAction
import com.dewijones92.totum.data.targets.TargetControl
import com.dewijones92.totum.data.targets.TargetEntry
import com.dewijones92.totum.data.targets.TargetQueueRequest
import com.dewijones92.totum.data.targets.TargetState
import com.dewijones92.totum.domain.ItemShields

/** Not an answer of the home server: the send was never made, because the device sleeps and is not to be woken. */
internal const val LEFT_ASLEEP = 428

internal val HomeAnswer.No.leftAsleep: Boolean get() = httpCode == LEFT_ASLEEP

internal fun TargetQueueRequest.wakeReason(): WakeReason {
    val first = items.firstOrNull { it.itemId == startItemId } ?: items.firstOrNull()
    return WakeReason.Plays(first?.let { ItemShields.titleOf(it) })
}

internal fun TargetControl.wakeReason(state: TargetState): WakeReason =
    if (action == TargetAction.WAKE) WakeReason.Picked else WakeReason.Plays(startsWith(state)?.titled())

private fun TargetControl.startsWith(state: TargetState): TargetEntry? = when (action) {
    TargetAction.PLAY -> state.current
    TargetAction.NEXT -> state.entries.getOrNull(state.at + 1)
    TargetAction.PREVIOUS -> state.entries.getOrNull((state.at - 1).coerceAtLeast(0))
    TargetAction.JUMP -> state.entries.firstOrNull { it.item.itemId == itemId }
        ?: index?.let(state.entries::getOrNull)
    else -> (edit as? QueueEdit.PlayInstead)?.let { asked ->
        state.entries.firstOrNull { it.item.itemId == asked.id }
    }
}

private fun TargetEntry.titled(): String = ItemShields.titleOf(item)
