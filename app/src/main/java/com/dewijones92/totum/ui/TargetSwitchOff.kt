package com.dewijones92.totum.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.data.targets.PendingSwitchOff
import com.dewijones92.totum.data.targets.SWITCH_OFF_CONFIRM_MS
import com.dewijones92.totum.data.targets.SwitchOffBox
import com.dewijones92.totum.data.targets.SwitchOffTick
import com.dewijones92.totum.data.targets.TargetState
import com.dewijones92.totum.data.targets.switchOffBox
import com.dewijones92.totum.di.AppContainer
import com.dewijones92.totum.settings.AppPreferences
import com.dewijones92.totum.targets.SwitchOffChoice
import com.dewijones92.totum.ui.queue.TargetStrip
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

internal class SwitchOffBoxState(
    val box: State<SwitchOffBox>,
    private val pending: MutableState<PendingSwitchOff?>,
    private val clock: () -> Long,
) {
    fun tick(choice: SwitchOffChoice, state: TargetState, switchOff: Boolean) {
        val decision = choice.tick(state, box.value, switchOff)
        if (decision !is SwitchOffTick.UpdateTimer) return
        pending.value = PendingSwitchOff(state.target.id, switchOff, clock())
        Diag.log(
            "targets",
            "dewidebug ${state.target.id}: the box shows the ticked switchOff=$switchOff until the Pi reports it, " +
                "for at most ${SWITCH_OFF_CONFIRM_MS}ms [piSwitchesOff=${state.sleep?.switchesOff}]",
        )
    }
}

@Composable
internal fun rememberSwitchOffBox(preferences: AppPreferences, live: TargetState): SwitchOffBoxState {
    val id = live.target.id
    val savedFlow = remember(preferences, id) {
        preferences.settings.map { id in it.switchOffTargets }.distinctUntilChanged()
    }
    val saved by savedFlow.collectAsStateWithLifecycle(id in preferences.settings.value.switchOffTargets)
    val pending = remember(id) { mutableStateOf<PendingSwitchOff?>(null) }
    val wake = remember(id) { mutableLongStateOf(0L) }
    LaunchedEffect(pending.value) {
        if (pending.value == null) return@LaunchedEffect
        delay(SWITCH_OFF_CONFIRM_MS)
        wake.longValue = System.currentTimeMillis()
    }
    val box = rememberUpdatedState(
        switchOffBox(live, saved, pending.value, maxOf(wake.longValue, System.currentTimeMillis())),
    )
    LaunchedEffect(box.value.pendingEnded) {
        val end = box.value.pendingEnded ?: return@LaunchedEffect
        val line = "dewidebug $id: the ticked switch off stops showing: ${end.why}"
        if (end.timedOut) Diag.warn("targets", line) else Diag.log("targets", line)
        pending.value = null
    }
    return remember(id) { SwitchOffBoxState(box, pending, System::currentTimeMillis) }
}

@Composable
internal fun rememberTargetStrip(
    container: AppContainer,
    latest: State<TargetState>,
    colour: State<Color>,
    switchOff: SwitchOffBoxState,
): @Composable (Modifier, @Composable () -> Unit) -> Unit {
    val targets = container.targets
    return remember(targets, latest.value.target.id) {
        val choice = SwitchOffChoice(targets, container.appPreferences::setSwitchOffWhenTimerEnds)
        val render: @Composable (Modifier, @Composable () -> Unit) -> Unit = { modifier, menu ->
            TargetStrip(
                targets = targets,
                state = latest.value,
                colour = colour.value,
                switchOff = switchOff.box.value,
                onSwitchOff = { switchOff.tick(choice, latest.value, it) },
                modifier = modifier,
                actions = menu,
            )
        }
        render
    }
}
