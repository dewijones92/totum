package com.dewijones92.totum.targets

import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.data.targets.SwitchOffBox
import com.dewijones92.totum.data.targets.SwitchOffTick
import com.dewijones92.totum.data.targets.TargetState
import com.dewijones92.totum.data.targets.switchOffTick

internal class SwitchOffChoice(
    private val deck: TargetDeck,
    private val save: (targetId: String, switchOff: Boolean) -> Unit,
) {
    fun tick(state: TargetState, shown: SwitchOffBox, switchOff: Boolean): SwitchOffTick {
        val id = state.target.id
        val decision = switchOffTick(state, switchOff)
        val outcome = when (decision) {
            is SwitchOffTick.UpdateTimer -> {
                save(id, switchOff)
                deck.changeSleepSwitchOff(id, decision)
                with(decision.ask) {
                    "saved on this phone for the next timer; sent to the Pi: SLEEP $kind " +
                        "onlySwitchOff=$onlySwitchOff switchOff=$switchOff seconds=$seconds fade=${fadeSeconds}s " +
                        "items=${itemIds.size} title=${title != null}"
                }
            }
            is SwitchOffTick.NoTimer -> {
                save(id, switchOff)
                "saved on this phone for the next timer; sent to the Pi: nothing"
            }
            is SwitchOffTick.CannotNameItems -> {
                deck.switchOffNotChanged(id, decision)
                "NOT saved on this phone and nothing sent to the Pi, so the box goes back to what the Pi's timer " +
                    "says and the strip says why"
            }
        }
        Diag.log(
            "targets",
            "dewidebug $id: switch off when the timer ends ${shown.checked} -> $switchOff, ticked on the phone " +
                "[shownFrom=${shown.source} timerArmed=${decision !is SwitchOffTick.NoTimer} " +
                "timer=${state.sleep?.kind ?: "none"} remainingMs=${state.sleep?.remainingMs} " +
                "itemsLeft=${state.sleep?.itemsLeft} piSwitchesOff=${state.sleep?.switchesOff}]: ${decision.why}; " +
                outcome,
        )
        return decision
    }
}
