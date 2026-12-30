package com.dewijones92.totum.clock

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.dewijones92.totum.R
import com.dewijones92.totum.ui.common.BackButton
import com.dewijones92.totum.ui.common.rememberTelling

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun BigSwitches(scene: BigScene, clock: ClockController, doors: BigDoors) {
    val choices = scene.memory.choices
    val choose = { chosen: ClockChoices -> clock.tell(ClockEvent.Choose(chosen), FROM) }
    val lockedWords = stringResource(R.string.clock_now_locked)
    val screenWords = if (choices.keepScreenOn) R.string.clock_screen_stays else R.string.clock_screen_sleeps
    val telling = rememberTelling()
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
        verticalArrangement = Arrangement.spacedBy(8.dp),
        itemVerticalAlignment = Alignment.CenterVertically,
    ) {
        BackButton({ doors.open(null) }, Modifier.testTag("clock-big-back"))
        FilterChip(
            selected = choices.keepScreenOn,
            onClick = { choose(choices.copy(keepScreenOn = !choices.keepScreenOn)) },
            label = { Text(stringResource(screenWords)) },
            modifier = Modifier.heightIn(min = TOUCH).testTag(SCREEN_ON_TAG),
        )
        FilterChip(
            selected = choices.dim,
            onClick = { choose(choices.copy(dim = !choices.dim)) },
            label = { Text(stringResource(if (choices.dim) R.string.clock_dim_on else R.string.clock_dim_off)) },
            modifier = Modifier.heightIn(min = TOUCH).testTag(DIM_TAG),
        )
        FilledTonalButton(
            onClick = {
                scene.lock.toggle("the padlock button of the big clock")
                telling.wentWell(lockedWords, ClockController.LOCK_TAG)
            },
            modifier = Modifier.heightIn(min = TOUCH).testTag(LOCK_TAG),
        ) { Text(stringResource(R.string.clock_lock)) }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun BigControls(scene: BigScene, clock: ClockController, doors: BigDoors) {
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterHorizontally),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        val timer = scene.timer
        val ready = scene.ready
        when {
            timer != null -> TimerControls(timer, scene, clock)
            ready != null -> ReadyControls(ready, clock, doors)
            scene.big == BigOf.Stopwatch -> StopwatchControls(scene.memory.stopwatch, clock)
        }
    }
}

@Composable
private fun TimerControls(timer: ClockTimer, scene: BigScene, clock: ClockController) {
    val ask = { ask: TimerAsk -> clock.tell(ClockEvent.Timer(timer.id, ask), FROM) }
    when (timer.state) {
        is TimerState.Ended -> {
            BigButton(R.string.clock_done, DONE_TAG) { clock.tell(ClockEvent.Remove(timer.id), FROM) }
            SmallButton(R.string.clock_add_minute, ADD_TAG) { ask(TimerAsk.Add()) }
            SmallButton(R.string.clock_again, "clock-again") { ask(TimerAsk.Again) }
        }
        is TimerState.Running -> BigButton(R.string.clock_pause, PAUSE_TAG) { ask(TimerAsk.Pause) }
        is TimerState.Paused -> BigButton(R.string.clock_go_on, GO_ON_TAG) { ask(TimerAsk.GoOn) }
    }
    if (!timer.ended) {
        More(timer, scene.memory, scene.now, clock) { SmallButton(R.string.clock_more_choices, MORE_TAG, it) }
    }
}

@Composable
internal fun More(
    timer: ClockTimer,
    memory: ClockMemory,
    now: State<Reading>,
    clock: ClockController,
    button: @Composable (onClick: () -> Unit) -> Unit,
) {
    var open by rememberSaveable(timer.id) { mutableStateOf(false) }
    button { open = true }
    if (open) TimerMore(timer, memory, now, clock) { open = false }
}

@Composable
private fun ReadyControls(ready: ReadyTimer, clock: ClockController, doors: BigDoors) {
    val start = rememberStarter(clock, "the big view of a ready-made timer") { doors.open(BigOf.Timer(it)) }
    Button(
        onClick = { start(ready.face, ready.lengthMs, ready.id) },
        modifier = Modifier.heightIn(min = START_HIGH).testTag(BIG_START_TAG),
    ) { Text(stringResource(R.string.clock_start), style = MaterialTheme.typography.headlineMedium) }
    OtherLength(ready.lengthMs) { start(ready.face, it, ready.id) }
}

@Composable
internal fun StopwatchControls(stopwatch: Stopwatch, clock: ClockController) {
    val ask = { ask: StopwatchAsk -> clock.tell(ClockEvent.OnStopwatch(ask), "the stopwatch") }
    if (stopwatch.running) {
        BigButton(R.string.clock_pause, "stopwatch-pause") { ask(StopwatchAsk.PAUSE) }
        if (stopwatch.mayLap) SmallButton(R.string.clock_lap, STOPWATCH_LAP_TAG) { ask(StopwatchAsk.LAP) }
    } else {
        val idle = stopwatch.state == StopwatchState.Idle
        val words = if (idle) R.string.clock_start else R.string.clock_go_on
        BigButton(words, "stopwatch-start") { ask(StopwatchAsk.START) }
        if (!idle) KeepStopwatch(clock)
        if (!idle) ResetStopwatch(stopwatch, clock)
    }
    if (stopwatch.laps.isNotEmpty()) {
        SmallButton(R.string.clock_lap_back, STOPWATCH_LAP_BACK_TAG) { ask(StopwatchAsk.TAKE_LAP_BACK) }
    }
}

@Composable
private fun OtherLength(fromMs: Long, onSet: (Long) -> Unit) {
    var asking by rememberSaveable { mutableStateOf(false) }
    SmallButton(R.string.clock_other_length, SET_TO_TAG) { asking = true }
    if (asking) {
        LengthDialog(fromMs, onDismiss = { asking = false }) {
            asking = false
            onSet(it)
        }
    }
}

@Composable
internal fun BigButton(words: Int, tag: String, onClick: () -> Unit) {
    Button(onClick = onClick, modifier = Modifier.heightIn(min = BUTTON_HIGH).testTag(tag)) {
        Text(stringResource(words), style = MaterialTheme.typography.titleLarge, textAlign = TextAlign.Center)
    }
}

@Composable
internal fun SmallButton(words: Int, tag: String, onClick: () -> Unit) {
    FilledTonalButton(onClick = onClick, modifier = Modifier.heightIn(min = BUTTON_HIGH).testTag(tag)) {
        Text(stringResource(words), style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center)
    }
}

@Composable
internal fun TroubleLine(scene: BigScene, trouble: EndSoundTrouble) {
    if (scene.timer == null && scene.ready == null) return
    Text(
        stringResource(trouble.words),
        style = MaterialTheme.typography.bodyLarge,
        textAlign = TextAlign.Center,
        modifier = Modifier.testTag(TROUBLE_TAG),
    )
}

private const val FROM = "the big view"
internal const val SCREEN_ON_TAG = "clock-screen-on"
internal const val DIM_TAG = "clock-dim"
internal const val LOCK_TAG = "clock-lock"
internal const val DONE_TAG = "clock-done"
internal const val ADD_TAG = "clock-add-minute"
internal const val PAUSE_TAG = "clock-pause"
internal const val GO_ON_TAG = "clock-go-on"
internal const val STOPWATCH_LAP_TAG = "stopwatch-lap"
internal const val STOPWATCH_LAP_BACK_TAG = "stopwatch-lap-back"
internal const val SET_TO_TAG = "clock-set-to"
internal const val BIG_START_TAG = "clock-big-start"
internal const val TROUBLE_TAG = "clock-trouble"
private val TOUCH = 48.dp
private val BUTTON_HIGH = 56.dp
private val START_HIGH = 96.dp
