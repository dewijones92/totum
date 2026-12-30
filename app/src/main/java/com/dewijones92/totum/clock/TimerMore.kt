package com.dewijones92.totum.clock

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.dewijones92.totum.R
import com.dewijones92.totum.reminders.kit.TimePickDialog
import java.time.Instant
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun TimerMore(
    timer: ClockTimer,
    memory: ClockMemory,
    now: State<Reading>,
    clock: ClockController,
    onDismiss: () -> Unit,
) {
    LaunchedEffect(timer.ended) { if (timer.ended) onDismiss() }
    if (timer.ended) return
    val tell = { event: ClockEvent -> clock.tell(event, "more about a timer") }
    val ask = { ask: TimerAsk -> tell(ClockEvent.Timer(timer.id, ask)) }
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        modifier = Modifier.testTag(MORE_SHEET_TAG),
    ) {
        Column(
            verticalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp)
                .padding(bottom = 24.dp),
        ) {
            WhichTimer(timer, now)
            PauseForChoices(timer) {
                ask(it)
                onDismiss()
            }
            ChangeTheTime(timer, clock) { ask(it) }
            Several(memory) {
                tell(it)
                onDismiss()
            }
            MoreButton(stringResource(R.string.clock_finish), FINISH_TAG) {
                ask(TimerAsk.Finish)
                onDismiss()
            }
        }
    }
}

@Composable
private fun WhichTimer(timer: ClockTimer, now: State<Reading>) {
    val context = LocalContext.current
    val left by remember(timer, now) { derivedStateOf { countdownDigits(timer.leftMs(now.value)) } }
    val ends by remember(timer, now, context) { derivedStateOf { context.endWords(timer, now.value) } }
    Text(
        "${LocalResources.current.title(timer.face, timer.lengthMs)} · $left",
        style = MaterialTheme.typography.titleLarge,
        fontWeight = FontWeight.Bold,
        modifier = Modifier.testTag(MORE_TITLE_TAG),
    )
    Text(ends, style = MaterialTheme.typography.bodyLarge)
}

@Composable
private fun PauseForChoices(timer: ClockTimer, onAsk: (TimerAsk) -> Unit) {
    val resources = LocalResources.current
    var other by rememberSaveable { mutableStateOf(false) }
    Group(R.string.clock_pause_for) {
        PAUSE_MINUTES.forEach { minutes ->
            val lengthMs = minutes * TimerLengths.MINUTE_MS
            MoreButton(resources.lengthWords(lengthMs), "$PAUSE_FOR_TAG-$minutes") {
                onAsk(TimerAsk.PauseFor(lengthMs))
            }
        }
        MoreButton(stringResource(R.string.clock_other_length), "$PAUSE_FOR_TAG-other") { other = true }
        if ((timer.state as? TimerState.Paused)?.goOnAfterMs != null) {
            MoreButton(stringResource(R.string.clock_stay_paused), STAY_PAUSED_TAG) { onAsk(TimerAsk.Pause) }
        }
    }
    if (other) {
        LengthDialog(FIRST_PAUSE_MS, onDismiss = { other = false }, title = R.string.clock_pause_for) {
            other = false
            onAsk(TimerAsk.PauseFor(it))
        }
    }
}

@Composable
private fun ChangeTheTime(timer: ClockTimer, clock: ClockController, onAsk: (TimerAsk) -> Unit) {
    var setting by rememberSaveable { mutableStateOf(false) }
    var picking by rememberSaveable { mutableStateOf(false) }
    Group(R.string.clock_change_time) {
        MoreButton(stringResource(R.string.clock_take_minute), TAKE_TAG) { onAsk(TimerAsk.Take()) }
        MoreButton(stringResource(R.string.clock_add_minute), ADD_TAG) { onAsk(TimerAsk.Add()) }
        MoreButton(stringResource(R.string.clock_add_five), ADD_FIVE_TAG) {
            onAsk(TimerAsk.Add(5 * TimerLengths.MINUTE_MS))
        }
        MoreButton(stringResource(R.string.clock_set_to), SET_TO_TAG) { setting = true }
        MoreButton(stringResource(R.string.clock_until), UNTIL_TAG) { picking = true }
    }
    if (setting) {
        LengthDialog(timer.leftMs(clock.now()), onDismiss = { setting = false }) {
            setting = false
            onAsk(TimerAsk.SetTo(it))
        }
    }
    if (picking) {
        val ends = remember { clock.now().let { Instant.ofEpochMilli(timer.endsAtWallMs(it)) } }
        UntilDialog(ends.atZone(ZoneId.systemDefault()).toLocalTime(), onDismiss = { picking = false }) {
            picking = false
            onAsk(TimerAsk.SetTo(UntilATime.next(it, clock.now().here()).lengthMs))
        }
    }
}

@Composable
private fun Several(memory: ClockMemory, onTell: (ClockEvent) -> Unit) {
    if (memory.mayPauseAll || memory.mayGoOnAll) {
        Group(R.string.clock_all_timers) { AllTimersButtons(memory, onTell) }
    }
}

@Composable
internal fun AllTimersButtons(memory: ClockMemory, onTell: (ClockEvent) -> Unit) {
    if (memory.mayPauseAll) {
        MoreButton(stringResource(R.string.clock_pause_all), PAUSE_ALL_TAG) { onTell(ClockEvent.PauseAll) }
    }
    if (memory.mayGoOnAll) {
        MoreButton(stringResource(R.string.clock_go_on_all), GO_ON_ALL_TAG) { onTell(ClockEvent.GoOnAll) }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Group(title: Int, content: @Composable () -> Unit) {
    Text(stringResource(title), style = MaterialTheme.typography.titleMedium)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        content()
    }
}

@Composable
private fun MoreButton(words: String, tag: String, onClick: () -> Unit) {
    FilledTonalButton(onClick = onClick, modifier = Modifier.heightIn(min = 48.dp).testTag(tag)) {
        Text(words, style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center)
    }
}

@Composable
internal fun UntilDialog(from: LocalTime, onDismiss: () -> Unit, onPick: (LocalTime) -> Unit) =
    TimePickDialog(stringResource(R.string.clock_until_title), from.withSecond(0).withNano(0), onPick, onDismiss)

internal fun Reading.here(): ZonedDateTime = Instant.ofEpochMilli(wallMs).atZone(ZoneId.systemDefault())

private val PAUSE_MINUTES = listOf(1, 2, 5, 10)
private const val FIRST_PAUSE_MS = 15 * TimerLengths.MINUTE_MS
internal const val MORE_TAG = "clock-more"
internal const val MORE_SHEET_TAG = "clock-more-sheet"
internal const val MORE_TITLE_TAG = "clock-more-title"
internal const val PAUSE_FOR_TAG = "clock-pause-for"
internal const val STAY_PAUSED_TAG = "clock-stay-paused"
internal const val TAKE_TAG = "clock-take-minute"
internal const val ADD_FIVE_TAG = "clock-add-five"
internal const val UNTIL_TAG = "clock-until"
internal const val FINISH_TAG = "clock-finish"
internal const val PAUSE_ALL_TAG = "clock-pause-all"
internal const val GO_ON_ALL_TAG = "clock-go-on-all"
