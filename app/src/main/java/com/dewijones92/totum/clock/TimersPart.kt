package com.dewijones92.totum.clock

import android.content.res.Resources
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Timer
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.dewijones92.totum.R
import com.dewijones92.totum.doors.FilledTimers
import com.dewijones92.totum.doors.Knock
import com.dewijones92.totum.ui.common.LocalSnackbarOffers
import com.dewijones92.totum.ui.common.rememberRemoveWithUndo
import com.dewijones92.totum.ui.settings.QuestCard
import com.dewijones92.totum.ui.settings.SnappingSlider
import com.dewijones92.totum.ui.settings.SwitchRow
import java.time.LocalTime

@Composable
internal fun TimersPart(clock: ClockController, onBig: (BigOf) -> Unit) {
    val memory by clock.view.collectAsStateWithLifecycle()
    val now = rememberSecondsNow(clock)
    val trouble = rememberEndSoundTrouble()
    memory.timers.forEach { GoingTimer(it, memory, now, clock, onBig) }
    AllTimers(memory, clock)
    NewTimer(memory, clock, onBig)
    trouble?.let {
        Text(
            stringResource(it.words),
            style = MaterialTheme.typography.bodyLarge,
            modifier = Modifier.padding(horizontal = 16.dp),
        )
    }
    MyTimers(memory.ready, clock, onBig)
    PastPart(memory, now, clock, onBig)
    ChoicesCard(memory.choices, clock)
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AllTimers(memory: ClockMemory, clock: ClockController) {
    if (!memory.mayPauseAll && !memory.mayGoOnAll) return
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
    ) { AllTimersButtons(memory) { clock.tell(it, "the timers page") } }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun GoingTimer(
    timer: ClockTimer,
    memory: ClockMemory,
    now: State<Reading>,
    clock: ClockController,
    onBig: (BigOf) -> Unit,
) {
    val digits by remember(timer, now) { derivedStateOf { countdownDigits(timer.leftMs(now.value)) } }
    val remove = rememberTimerRemover(clock)
    val ask = { ask: TimerAsk -> clock.tell(ClockEvent.Timer(timer.id, ask), "the timers page") }
    val context = LocalContext.current
    Card(
        onClick = { onBig(BigOf.Timer(timer.id)) },
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp).testTag("$GOING_TAG-${timer.id}"),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(LocalResources.current.title(timer.face, timer.lengthMs), style = MaterialTheme.typography.titleMedium)
            val end = timer.state as? TimerState.Ended
            Text(
                end?.let { context.endedWords(it) } ?: digits,
                style = MaterialTheme.typography.displaySmall,
                fontWeight = FontWeight.Bold,
            )
            val stands by remember(timer, now, context) { derivedStateOf { context.standsWords(timer, now.value) } }
            stands.forEach { Text(it, style = MaterialTheme.typography.bodyLarge) }
            timer.askedBy?.let {
                Text(stringResource(R.string.clock_asked_by, it), style = MaterialTheme.typography.bodyMedium)
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                when (timer.state) {
                    is TimerState.Running -> RowButton(R.string.clock_pause) { ask(TimerAsk.Pause) }
                    is TimerState.Paused -> RowButton(R.string.clock_go_on) { ask(TimerAsk.GoOn) }
                    is TimerState.Ended -> RowButton(R.string.clock_again) { ask(TimerAsk.Again) }
                }
                RowButton(R.string.clock_add_minute) { ask(TimerAsk.Add()) }
                if (!timer.ended) {
                    More(timer, memory, now, clock) { RowButton(R.string.clock_more_choices, onClick = it) }
                }
                RowButton(R.string.clock_delete) { remove(timer) }
            }
        }
    }
}

@Composable
private fun RowButton(words: Int, onClick: () -> Unit) {
    TextButton(onClick = onClick) { Text(stringResource(words)) }
}

@Composable
private fun rememberTimerRemover(clock: ClockController): (ClockTimer) -> Unit {
    val resources = LocalResources.current
    return rememberRemoveWithUndo(
        offers = LocalSnackbarOffers.current,
        undoLabel = stringResource(R.string.clock_undo),
        tag = ClockController.TAG,
        duration = SnackbarDuration.Long,
        removedMessage = { gone: ClockTimer ->
            resources.getString(R.string.clock_deleted, resources.title(gone.face, gone.lengthMs))
        },
        remove = { timer: ClockTimer ->
            timer.takeUnless { clock.tell(ClockEvent.Remove(timer.id), "the timers page").refused }
        },
        restore = { clock.tell(ClockEvent.PutBack(it), "undo") },
    )
}

@Composable
private fun NewTimer(memory: ClockMemory, clock: ClockController, onBig: (BigOf) -> Unit) {
    var lengthMs by rememberSaveable { mutableLongStateOf(memory.recentLengthsMs.firstOrNull() ?: FIRST_LENGTH_MS) }
    var name by rememberSaveable { mutableStateOf("") }
    var saving by rememberSaveable { mutableStateOf(false) }
    var until by rememberSaveable { mutableStateOf<LocalTime?>(null) }
    val start = rememberStarter(clock, "the timers page") {
        name = ""
        until = null
        onBig(BigOf.Timer(it))
    }
    TakeWhatWasFilledIn {
        lengthMs = it.lengthMs ?: lengthMs
        until = null
        name = it.name
    }
    QuestCard(Icons.Outlined.Timer, stringResource(R.string.clock_new_timer)) {
        if (name.isNotEmpty()) {
            Text(
                stringResource(R.string.clock_filled_in, name),
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.testTag(FILLED_TAG),
            )
        }
        val end = until
        if (end == null) {
            LengthSetter(lengthMs, { lengthMs = it })
            StartOrKeep(TimerLengths.allowed(lengthMs), { start(Face(name), lengthMs) }) { saving = true }
        } else {
            UntilLine(end, clock) { start(Face(name), it, untilATime = true) }
        }
        UntilChoice(chosen = end != null, clock) { until = it }
        QuickLengths(memory) { start(Face(), it) }
    }
    if (saving) {
        TimerEditor(R.string.clock_new_ready, Face(name), lengthMs, onDismiss = { saving = false }) { face, chosenMs ->
            (clock.keepNewReady(face, chosenMs, "the timers page") != null).also { kept -> saving = !kept }
        }
    }
}

@Composable
private fun StartOrKeep(allowed: Boolean, onStart: () -> Unit, onKeep: () -> Unit) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        Button(
            onClick = onStart,
            enabled = allowed,
            modifier = Modifier.weight(1f).heightIn(min = 64.dp).testTag(START_TAG),
        ) { Text(stringResource(R.string.clock_start), style = MaterialTheme.typography.titleLarge) }
        TextButton(onClick = onKeep, enabled = allowed, modifier = Modifier.weight(1f).testTag(KEEP_TAG)) {
            Text(stringResource(R.string.clock_keep))
        }
    }
}

@Composable
private fun UntilLine(end: LocalTime, clock: ClockController, onStart: (Long) -> Unit) {
    val now by rememberSecondsNow(clock)
    val next = UntilATime.next(end, now.here())
    val at = LocalContext.current.atTime(now.wallMs + next.lengthMs)
    val words = if (next.tomorrow) R.string.clock_until_tomorrow else R.string.clock_until_today
    Text(
        stringResource(words, at, LocalResources.current.lengthWords(next.lengthMs)),
        style = MaterialTheme.typography.titleLarge,
        modifier = Modifier.testTag(UNTIL_LINE_TAG),
    )
    Button(
        onClick = { onStart(UntilATime.next(end, clock.now().here()).lengthMs) },
        enabled = TimerLengths.allowed(next.lengthMs),
        modifier = Modifier.fillMaxWidth().heightIn(min = 64.dp).testTag(START_TAG),
    ) { Text(stringResource(R.string.clock_start), style = MaterialTheme.typography.titleLarge) }
}

@Composable
private fun UntilChoice(chosen: Boolean, clock: ClockController, onChange: (LocalTime?) -> Unit) {
    var picking by rememberSaveable { mutableStateOf(false) }
    if (chosen) {
        TextButton(onClick = { onChange(null) }) { Text(stringResource(R.string.clock_until_not)) }
    }
    TextButton(onClick = { picking = true }, modifier = Modifier.testTag(UNTIL_TAG)) {
        Text(stringResource(R.string.clock_until))
    }
    if (picking) {
        val from = remember { clock.now().here().toLocalTime().plusMinutes(UNTIL_FROM_NOW_MINUTES) }
        UntilDialog(from, onDismiss = { picking = false }) {
            picking = false
            onChange(it)
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun QuickLengths(memory: ClockMemory, onStart: (Long) -> Unit) {
    val resources = LocalResources.current
    Text(stringResource(R.string.clock_quick), style = MaterialTheme.typography.bodyMedium)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        TimerLengths.offered(memory.recentLengthsMs).forEach { quick ->
            AssistChip(
                onClick = { onStart(quick) },
                label = { Text(resources.lengthWords(quick), style = MaterialTheme.typography.titleMedium) },
                modifier = Modifier.heightIn(min = 48.dp).testTag("$QUICK_TAG-${quick / TimerLengths.SECOND_MS}"),
            )
        }
    }
}

@Composable
private fun TakeWhatWasFilledIn(use: (Knock.FillTimer) -> Unit) {
    val filled by FilledTimers.waiting.collectAsStateWithLifecycle()
    LaunchedEffect(filled) {
        use(filled ?: return@LaunchedEffect)
        FilledTimers.taken()
    }
}

@Composable
private fun ChoicesCard(choices: ClockChoices, clock: ClockController) {
    val choose = { chosen: ClockChoices -> clock.tell(ClockEvent.Choose(chosen), "the timers page") }
    val resources = LocalResources.current
    QuestCard(Icons.Outlined.Tune, stringResource(R.string.clock_choices)) {
        SwitchRow(
            label = stringResource(R.string.clock_choice_half),
            summary = stringResource(R.string.clock_choice_half_summary),
            checked = choices.signHalfWay,
            onCheckedChange = { choose(choices.copy(signHalfWay = it)) },
        )
        SnappingSlider(
            label = stringResource(R.string.clock_choice_minutes),
            value = choices.signMinutesLeft,
            range = ClockChoices.SIGN_MINUTES,
            step = 1,
            shown = {
                if (it == 0) resources.getString(R.string.clock_choice_off) else resources.minutes(it)
            },
            tag = SIGN_MINUTES_TAG,
        ) { choose(choices.copy(signMinutesLeft = it)) }
        SnappingSlider(
            label = stringResource(R.string.clock_choice_sound),
            value = choices.endSoundSeconds,
            range = ClockChoices.END_SOUND_SECONDS,
            step = SOUND_STEP_SECONDS,
            shown = { resources.lengthWords(it * TimerLengths.SECOND_MS) },
            tag = END_SOUND_TAG,
        ) { choose(choices.copy(endSoundSeconds = it)) }
    }
}

private fun Resources.minutes(minutes: Int) = getString(R.string.clock_minutes_short, minutes)

private const val FIRST_LENGTH_MS = 5 * TimerLengths.MINUTE_MS
private const val SOUND_STEP_SECONDS = 10
private const val UNTIL_FROM_NOW_MINUTES = 30L
internal const val UNTIL_LINE_TAG = "clock-until-line"
internal const val GOING_TAG = "clock-going"
internal const val FILLED_TAG = "clock-filled-in"
internal const val START_TAG = "clock-start"
internal const val KEEP_TAG = "clock-keep"
internal const val QUICK_TAG = "clock-quick"
internal const val SIGN_MINUTES_TAG = "clock-sign-minutes"
internal const val END_SOUND_TAG = "clock-end-sound"
