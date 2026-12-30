package com.dewijones92.totum.data.targets

import com.dewijones92.totum.data.queue.PlayPlacement

private val STARTING_ACTIONS =
    setOf(TargetAction.PLAY, TargetAction.NEXT, TargetAction.PREVIOUS, TargetAction.JUMP, TargetAction.WAKE)

/** The Pi opens its link to the device for this, which wakes one that is asleep. */
public val TargetControl.needsTheDeviceOn: Boolean
    get() = action in STARTING_ACTIONS || edit?.startsAnItem == true

/** The same for a queue sent to a device in this [state]: only queueing behind what is loaded starts nothing. */
public fun TargetQueueRequest.needsTheDeviceOn(state: TargetState): Boolean {
    val loaded = PlayPlacement.somethingLoaded(state.current != null, currentEnded = state.ranOut)
    return PlayPlacement.of(mode).startsRun(somethingPlaying = loaded)
}

/** What would come on if something started here now. Null when nothing sleeps, or nobody can wake it from afar. */
public val TargetState.wouldWake: String?
    get() = when {
        playing || target.kind == TargetKind.OWN_DEVICE -> null
        power == TargetPower.ASLEEP && !switchedOnByHand -> target.label
        else -> alsoWakes
    }

/** What plays on the screen of device [id]: there itself, on a stick shown on it, or on the TV that shows it. */
public fun List<TargetState>.playingOnTheScreenOf(id: String): List<TargetState> {
    val screen = firstOrNull { it.target.id == id }?.shownOn ?: id
    return filter { it.playing && (it.shownOn ?: it.target.id) == screen }
}
