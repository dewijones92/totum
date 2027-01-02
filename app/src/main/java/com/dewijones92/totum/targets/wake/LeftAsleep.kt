package com.dewijones92.totum.targets.wake

import com.dewijones92.totum.data.backup.titleOf
import com.dewijones92.totum.data.home.HomeAnswer
import com.dewijones92.totum.data.queue.QueueEdit
import com.dewijones92.totum.data.targets.TargetAction
import com.dewijones92.totum.data.targets.TargetControl
import com.dewijones92.totum.data.targets.TargetEntry
import com.dewijones92.totum.data.targets.TargetPower
import com.dewijones92.totum.data.targets.TargetQueueRequest
import com.dewijones92.totum.data.targets.TargetState
import com.dewijones92.totum.data.targets.playingOnTheScreenOf
import com.dewijones92.totum.data.targets.wouldWake
import com.dewijones92.totum.domain.ItemShields

/** Not an answer of the home server: the send was never made, because the device sleeps and is not to be woken. */
internal const val LEFT_ASLEEP = 428

internal val HomeAnswer.No.leftAsleep: Boolean get() = httpCode == LEFT_ASLEEP

/** What a device that was woken from away is on for. */
enum class OnFor { NOTHING, SOMETHING, NOT_ON }

/** By the last look at the devices, of which the TV that a stick is shown on is one. */
internal fun List<TargetState>.onFor(id: String): OnFor {
    val state = firstOrNull { it.target.id == id }
    val screen = state?.shownOn?.let { tv -> firstOrNull { it.target.id == tv } } ?: state
    return when {
        state == null || state.power == TargetPower.ASLEEP || screen?.power == TargetPower.ASLEEP -> OnFor.NOT_ON
        playingOnTheScreenOf(id).isNotEmpty() || state.starting -> OnFor.SOMETHING
        state.wouldWake != null -> OnFor.NOT_ON
        else -> OnFor.NOTHING
    }
}

/** What came of the button on the notice about a device that was left on. */
sealed interface OffFromTheNotice {
    data object Off : OffFromTheNotice

    data class NotOff(val why: String) : OffFromTheNotice

    /** Somebody uses it by now. */
    data object InUse : OffFromTheNotice

    /** The tap is too old: nobody expects the device to go off now. */
    data object AskAgain : OffFromTheNotice
}

/** How long a tap on "Switch it off" may wait for a network. */
internal const val A_TAP_COUNTS_FOR_MS = 5 * 60_000L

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
