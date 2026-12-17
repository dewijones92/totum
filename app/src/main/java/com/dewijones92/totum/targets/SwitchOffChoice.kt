package com.dewijones92.totum.targets

import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.data.targets.SwitchOffBox
import com.dewijones92.totum.data.targets.SwitchOffTick
import com.dewijones92.totum.data.targets.TargetAction
import com.dewijones92.totum.data.targets.TargetControl
import com.dewijones92.totum.data.targets.TargetState
import com.dewijones92.totum.data.targets.switchOffTick

internal class SwitchOffChoice(
    private val deck: TargetDeck,
    private val save: (targetId: String, switchOff: Boolean) -> Unit,
) {
    fun tick(state: TargetState, shown: SwitchOffBox, switchOff: Boolean): SwitchOffTick {
        val id = state.target.id
        val decision = switchOffTick(state, switchOff)
        save(id, switchOff)
        val sent = when (decision) {
            is SwitchOffTick.UpdateTimer -> {
                deck.act(id, TargetControl(TargetAction.SLEEP, sleep = decision.ask))
                with(decision.ask) {
                    "SLEEP $kind onlySwitchOff=$onlySwitchOff switchOff=$switchOff seconds=$seconds " +
                        "fade=${fadeSeconds}s items=${itemIds.size} title=${title != null}"
                }
            }
            is SwitchOffTick.NoTimer, is SwitchOffTick.CannotNameItems -> "nothing"
        }
        Diag.log(
            "targets",
            "dewidebug $id: switch off when the timer ends ${shown.checked} -> $switchOff, ticked on the phone " +
                "[shownFrom=${shown.source} timerArmed=${decision !is SwitchOffTick.NoTimer} " +
                "timer=${state.sleep?.kind ?: "none"} remainingMs=${state.sleep?.remainingMs} " +
                "itemsLeft=${state.sleep?.itemsLeft} piSwitchesOff=${state.sleep?.switchesOff}]: ${decision.why}; " +
                "saved on this phone for the next timer; sent to the Pi: $sent",
        )
        return decision
    }
}
