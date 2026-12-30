package com.dewijones92.totum.targets.wake

import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.data.targets.TargetPower
import com.dewijones92.totum.data.targets.TargetState
import com.dewijones92.totum.data.targets.playingOnTheScreenOf
import com.dewijones92.totum.data.targets.wouldWake
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.util.concurrent.ConcurrentHashMap

/** A device this phone woke, until something plays there, it goes off, or some minutes have passed. */
data class Woken(
    val id: String,
    val label: String,
    val fromAway: Boolean,
    val sentAtMs: Long,
    val awake: Boolean = false,
    /** What it was woken for is not playing yet. */
    val starting: Boolean = false,
    val canSwitchOff: Boolean = false,
    /** Asked to switch off, and not answered yet. */
    val goingOff: Boolean = false,
) {
    /** Until it is on and settled, the way back is only for somebody who has already left it. */
    fun offersTheWayBack(chosen: String?): Boolean =
        canSwitchOff && !goingOff && (chosen != id || awake && !starting)
}

/** The look at a device that was woken from away, which has to outlive the app. */
interface LaterLook {
    fun lookLater(woken: Woken)

    /** The look, and the notice it may have left. */
    fun notNeeded(id: String)

    /** Only the notice, because it is not true any more. */
    fun clearNotice(id: String)

    object None : LaterLook {
        override fun lookLater(woken: Woken) = Unit

        override fun notNeeded(id: String) = Unit

        override fun clearNotice(id: String) = Unit
    }
}

/** What this phone woke and can still be taken back, whichever device is chosen by now (ADR 359). */
class WayBack(
    private val later: LaterLook = LaterLook.None,
    private val nowMs: () -> Long = { System.nanoTime() / NANOS_PER_MS },
) {
    private val held = MutableStateFlow<List<Woken>>(emptyList())
    val woken: StateFlow<List<Woken>> = held.asStateFlow()

    /** What each device was on for at the last look. A notice about one can be older than this process. */
    private val lastOnFor = ConcurrentHashMap<String, OnFor>()

    /** Whether it was not held yet. */
    fun sent(state: TargetState, fromAway: Boolean): Boolean {
        val now = Woken(
            state.target.id,
            state.target.label,
            fromAway,
            nowMs(),
            canSwitchOff = state.canSwitchOff,
        )
        val isNew = held.value.none { it.id == now.id }
        held.update { all -> all.filterNot { it.id == now.id } + now }
        Diag.log(TAG, "${now.id}: this phone wakes it [fromAway=$fromAway canSwitchOff=${now.canSwitchOff}]")
        if (fromAway && now.canSwitchOff) later.lookLater(now)
        return isNew
    }

    fun refused(id: String) = drop(id, "the home server refused what would have woken it", keepTheLook = false)

    fun comingOn(id: String): Boolean = held.value.any { it.id == id && !it.awake && !it.goingOff }

    fun goingOff(id: String, asked: Boolean) =
        held.update { all -> all.map { if (it.id == id) it.copy(goingOff = asked) else it } }

    fun putAway(id: String) = drop(id, "it is to stay on", keepTheLook = false)

    fun switchedOff(id: String) = drop(id, "it is off", keepTheLook = false)

    fun seen(states: List<TargetState>) = states.forEach { state ->
        val id = state.target.id
        val plays = states.playingOnTheScreenOf(id).isNotEmpty()
        // A start may still fail, and then the notice was true all the time.
        if (plays || !state.starting) {
            val onFor = states.onFor(id)
            if (lastOnFor.put(id, onFor) != onFor && onFor != OnFor.NOTHING) later.clearNotice(id)
        }
        held.value.firstOrNull { it.id == id }?.let { seen(it, state, plays) }
    }

    private fun seen(woken: Woken, state: TargetState, plays: Boolean) {
        val age = nowMs() - woken.sentAtMs
        val isAwake = state.power == TargetPower.ON && state.wouldWake == null
        val over = if (isAwake && plays) PLAYS_THERE else whyOver(woken, state, isAwake, age)
        if (over != null) return drop(woken.id, over, keepTheLook = over == SHOWN_LONG_ENOUGH || over == PLAYS_THERE)
        val awake = isAwake || woken.awake
        if (awake == woken.awake && state.starting == woken.starting) return
        if (!woken.awake) Diag.log(TAG, "${woken.id}: awake=$awake ${age}ms after this phone woke it")
        held.update { all ->
            all.map { if (it.id == woken.id) it.copy(awake = awake, starting = state.starting) else it }
        }
    }

    private fun whyOver(woken: Woken, state: TargetState, isAwake: Boolean, age: Long): String? = when {
        woken.awake && state.wouldWake != null -> "it sleeps again"
        woken.awake -> SHOWN_LONG_ENOUGH.takeIf { age > SHOWN_FOR_MS }
        isAwake -> null
        else -> "it did not come on".takeIf { age > COMES_ON_WITHIN_MS }
    }

    /** What plays there may stop soon, so then the later look is still made. */
    private fun drop(id: String, why: String, keepTheLook: Boolean) {
        if (held.value.any { it.id == id }) Diag.log(TAG, "$id: no way back is offered any more: $why")
        held.update { all -> all.filterNot { it.id == id } }
        if (!keepTheLook) later.notNeeded(id)
    }

    companion object {
        const val SHOWN_FOR_MS: Long = 10 * 60_000L
        const val COMES_ON_WITHIN_MS: Long = 90_000L
        private const val SHOWN_LONG_ENOUGH = "it was offered for some minutes"
        private const val PLAYS_THERE = "something plays there"
        private const val NANOS_PER_MS = 1_000_000L
        private const val TAG = "wake"
    }
}

/** Something plays on the device that is to be switched off from a list, where that is not in view. */
data class OffQuestion(val id: String, val label: String, val playing: String)

/** The one place a home device is woken from, and taken back. */
class Wakes(val gate: WakeGate = WakeGate(), val wayBack: WayBack = WayBack())
