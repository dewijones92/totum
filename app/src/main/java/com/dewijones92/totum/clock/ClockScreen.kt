package com.dewijones92.totum.clock

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.dewijones92.totum.R
import com.dewijones92.totum.dailyalarms.DailyAlarmsActivity
import com.dewijones92.totum.doors.FilledTimers
import com.dewijones92.totum.tell.Teller
import com.dewijones92.totum.ui.common.BackHeader
import com.dewijones92.totum.ui.common.MessagesHereOutsideTheShell
import com.dewijones92.totum.ui.common.rememberTelling
import com.dewijones92.totum.ui.settings.NavRow

private enum class ClockPart(val words: Int) {
    TIMERS(R.string.clock_part_timers),
    STOPWATCH(R.string.clock_part_stopwatch),
    CLOCK(R.string.clock_part_clock),
}

@Composable
fun ClockScreen(
    clock: ClockController,
    onBack: () -> Unit,
    onBig: (BigOf) -> Unit,
    modifier: Modifier = Modifier,
    teller: Teller? = null,
) = MessagesHereOutsideTheShell(teller, modifier.fillMaxSize()) {
    val locked by clock.padlock.locked.collectAsStateWithLifecycle()
    var part by rememberSaveable { mutableStateOf(ClockPart.TIMERS) }
    val filled by FilledTimers.waiting.collectAsStateWithLifecycle()
    LaunchedEffect(filled) { if (filled != null) part = ClockPart.TIMERS }
    Surface(Modifier.fillMaxSize()) {
        Box(contentAlignment = Alignment.TopCenter) {
            Column(
                verticalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier
                    .widthIn(max = WIDEST)
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(bottom = 80.dp),
            ) {
                BackHeader(stringResource(R.string.clock_name), onBack, scrollsAway = false)
                if (locked) {
                    LockedNote { onBig(clock.view.value.whatTheLockGuards(clock.now())) }
                } else {
                    PartChoice(part) { part = it }
                    when (part) {
                        ClockPart.TIMERS -> TimersPart(clock, onBig)
                        ClockPart.STOPWATCH -> StopwatchPart(clock, onBig)
                        ClockPart.CLOCK -> ClockPartOfThePage(clock, onBig)
                    }
                }
            }
        }
    }
}

@Composable
internal fun ClockInSettings(clock: ClockController, onBack: () -> Unit, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    ClockScreen(clock, onBack, { context.startActivity(ClockActivity.intent(context, it)) }, modifier)
}

@Composable
private fun LockedNote(onOpen: () -> Unit) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(16.dp),
        modifier = Modifier.fillMaxWidth().padding(24.dp),
    ) {
        Text(
            stringResource(R.string.clock_locked_note),
            style = MaterialTheme.typography.titleLarge,
            textAlign = TextAlign.Center,
        )
        BigButton(R.string.clock_locked_open, LOCKED_OPEN_TAG, onOpen)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PartChoice(chosen: ClockPart, onChoose: (ClockPart) -> Unit) {
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
    ) {
        ClockPart.entries.forEach { part ->
            FilterChip(
                selected = part == chosen,
                onClick = { onChoose(part) },
                label = { Text(stringResource(part.words)) },
                modifier = Modifier.heightIn(min = 48.dp).testTag("$PART_TAG-$part"),
            )
        }
    }
}

@Composable
private fun ClockPartOfThePage(clock: ClockController, onBig: (BigOf) -> Unit) {
    val now by rememberSecondsNow(clock)
    val context = LocalContext.current
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(16.dp),
        modifier = Modifier.fillMaxWidth().padding(16.dp),
    ) {
        Text(context.atTime(now.wallMs), style = MaterialTheme.typography.displayLarge, textAlign = TextAlign.Center)
        BigButton(R.string.clock_show_big, SHOW_BIG_TAG) { onBig(BigOf.Clock) }
    }
    NavRow(stringResource(R.string.clock_open_alarms)) { context.startActivity(DailyAlarmsActivity.intent(context)) }
}

internal class TimerStarter(private val start: (Face, Long, String?, Boolean) -> Unit) {
    operator fun invoke(face: Face, lengthMs: Long, readyId: String? = null, untilATime: Boolean = false) =
        start(face, lengthMs, readyId, untilATime)
}

@Composable
internal fun rememberStarter(clock: ClockController, source: String, onStarted: (String) -> Unit): TimerStarter {
    val telling = rememberTelling()
    val refused = stringResource(R.string.clock_not_started, ClockMachine.MOST_TIMERS)
    return remember(clock, source, telling, refused, onStarted) {
        TimerStarter { face, lengthMs, readyId, untilATime ->
            val id = clock.start(face, lengthMs, source, readyId, untilATime = untilATime)
            if (id == null) telling.failed(refused, ClockController.TAG) else onStarted(id)
        }
    }
}

internal const val LOCKED_OPEN_TAG = "clock-locked-open"
internal const val PART_TAG = "clock-part"
internal const val SHOW_BIG_TAG = "clock-show-big"
private val WIDEST = 640.dp
