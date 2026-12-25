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

private fun finished(look: TargetLook): Boolean {
    if (look.positionMs <= 0 || look.live) return false
    val length = look.durationMs?.takeIf { it > 0 } ?: return false
    return isNearlyFinished(look.positionMs, length)
}

public data class TargetPlayBegan(val target: Target, val item: PlayableItem)

public data class TargetPlaysSeen(val began: List<TargetPlayBegan>, val playing: Map<String, String>)

public object TargetPlayLog {

    public fun seen(before: Map<String, String>, listed: List<TargetState>): TargetPlaysSeen =
        seenIn(before, listed.map { it.toLook() })

    public fun seenIn(before: Map<String, String>, looks: List<TargetLook>): TargetPlaysSeen {
        val began = mutableListOf<TargetPlayBegan>()
        val playing = LinkedHashMap<String, String>()
        looks.forEach { look ->
            val entry = look.current ?: return@forEach
            val itemId = entry.item.itemId
            if (look.settledPlaying) {
                playing[look.target.id] = itemId
                val item = entry.toQueueEntry()?.item
                if (before[look.target.id] != itemId && item != null) began += TargetPlayBegan(look.target, item)
            } else if (finished(look)) {
                if (before[look.target.id] != null) {
                    Diag.log(
                        "targets",
                        "dewidebug ${look.target.label}: $itemId played to its end (position=${look.positionMs}ms " +
                            "of ${look.durationMs}ms), so playing it again counts as a new play",
                    )
                }
            } else {
                before[look.target.id]?.let { playing[look.target.id] = it }
            }
        }
        return TargetPlaysSeen(began, playing)
    }
}
