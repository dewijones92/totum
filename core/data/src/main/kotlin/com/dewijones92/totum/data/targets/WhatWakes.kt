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

/** What would come on if something started here now. Null when nothing sleeps, or it is switched on by hand. */
public val TargetState.wouldWake: String?
    get() = if (power == TargetPower.ASLEEP && !switchedOnByHand) target.label else alsoWakes
