package com.dewijones92.totum.data.targets

import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.domain.PlayableItem
import com.dewijones92.totum.domain.isNearlyFinished

public val Target.kindEmoji: String get() = kind.label.substringBefore(' ')

public fun Target.markLabel(): String = "$kindEmoji $label"

public enum class OnDeviceState { PLAYING, STARTING, PAUSED }

public data class OnDevice(val target: Target, val state: OnDeviceState, val positionMs: Long)

public object TargetPlacement {

    public fun itemsOnDevices(listed: List<TargetState>): Map<String, OnDevice> {
        val result = LinkedHashMap<String, OnDevice>()
        listed.mapNotNull(::onDevice)
            .sortedBy { (_, on) -> on.state.ordinal }
            .forEach { (itemId, on) -> result.putIfAbsent(itemId, on) }
        return result
    }

    private fun onDevice(state: TargetState): Pair<String, OnDevice>? {
        val itemId = state.current?.item?.itemId ?: return null
        val on = when {
            state.starting -> OnDevice(state.target, OnDeviceState.STARTING, 0)
            state.playing -> OnDevice(state.target, OnDeviceState.PLAYING, 0)
            inProgress(state) -> OnDevice(state.target, OnDeviceState.PAUSED, state.positionMs)
            else -> return null
        }
        return itemId to on
    }

    private fun inProgress(state: TargetState): Boolean {
        if (state.positionMs <= 0 || state.isLive) return false
        val length = state.durationMs?.takeIf { it > 0 } ?: return true
        return !isNearlyFinished(state.positionMs, length)
    }
}

private fun finished(state: TargetState): Boolean {
    if (state.positionMs <= 0 || state.isLive) return false
    val length = state.durationMs?.takeIf { it > 0 } ?: return false
    return isNearlyFinished(state.positionMs, length)
}

public data class TargetPlayBegan(val target: Target, val item: PlayableItem)

public data class TargetPlaysSeen(val began: List<TargetPlayBegan>, val playing: Map<String, String>)

public object TargetPlayLog {

    public fun seen(before: Map<String, String>, listed: List<TargetState>): TargetPlaysSeen {
        val began = mutableListOf<TargetPlayBegan>()
        val playing = LinkedHashMap<String, String>()
        listed.forEach { state ->
            val entry = state.current ?: return@forEach
            val itemId = entry.item.itemId
            if (state.playing && !state.starting) {
                playing[state.target.id] = itemId
                val item = entry.toQueueEntry()?.item
                if (before[state.target.id] != itemId && item != null) began += TargetPlayBegan(state.target, item)
            } else if (finished(state)) {
                if (before[state.target.id] != null) {
                    Diag.log(
                        "targets",
                        "dewidebug ${state.target.label}: $itemId played to its end (position=${state.positionMs}ms " +
                            "of ${state.durationMs}ms), so playing it again counts as a new play",
                    )
                }
            } else {
                before[state.target.id]?.let { playing[state.target.id] = it }
            }
        }
        return TargetPlaysSeen(began, playing)
    }
}
