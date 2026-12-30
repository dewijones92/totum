package com.dewijones92.totum.clock

import android.content.Context
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.History
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.unit.dp
import com.dewijones92.totum.R
import com.dewijones92.totum.jobs.agoText
import com.dewijones92.totum.ui.common.LocalSnackbarOffers
import com.dewijones92.totum.ui.common.rememberRemoveWithUndo
import com.dewijones92.totum.ui.common.rememberTelling
import com.dewijones92.totum.ui.settings.QuestCard

@Composable
internal fun PastPart(memory: ClockMemory, now: State<Reading>, clock: ClockController, onBig: (BigOf) -> Unit) {
    val past = memory.past
    if (past.isEmpty()) return
    var all by rememberSaveable { mutableStateOf(false) }
    val start = rememberStarter(clock, "what ended lately") { onBig(BigOf.Timer(it)) }
    val empty = rememberPastEmptier(clock)
    QuestCard(Icons.Outlined.History, stringResource(R.string.clock_past), Modifier.testTag(PAST_TAG)) {
        past.take(if (all) past.size else SHOWN_AT_FIRST).forEach { run ->
            PastRow(run, now) {
                if (run is PastRun.OfTimer) {
                    start(run.face, run.lengthMs, run.readyId?.takeIf { memory.readyTimer(it) != null })
                }
            }
        }
        if (past.size > SHOWN_AT_FIRST) {
            TextButton(onClick = { all = !all }, modifier = Modifier.testTag(PAST_ALL_TAG)) {
                Text(
                    if (all) {
                        stringResource(R.string.clock_past_fewer)
                    } else {
                        stringResource(R.string.clock_past_all, past.size)
                    },
                )
            }
        }
        TextButton(onClick = { empty(past) }, modifier = Modifier.testTag(PAST_EMPTY_TAG)) {
            Text(stringResource(R.string.clock_past_empty))
        }
    }
}

@Composable
private fun PastRow(run: PastRun, now: State<Reading>, onAgain: () -> Unit) {
    val context = LocalContext.current
    val resources = LocalResources.current
    val ago by remember(run, now, context) {
        derivedStateOf { context.agoText(run.endedWallMs, now.value.wallMs) }
    }
    Column(
        verticalArrangement = Arrangement.spacedBy(2.dp),
        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp).testTag("$PAST_TAG-${run.key}"),
    ) {
        val title = when (run) {
            is PastRun.OfTimer -> resources.title(run.face, run.lengthMs)
            is PastRun.OfStopwatch ->
                resources.getString(R.string.clock_past_stopwatch, stopwatchDigits(run.ranMs))
        }
        Text("$title · $ago", style = MaterialTheme.typography.titleMedium)
        context.pastWords(run).forEach { Text(it, style = MaterialTheme.typography.bodyMedium) }
        if (run is PastRun.OfTimer) {
            TextButton(onClick = onAgain, modifier = Modifier.testTag("$PAST_AGAIN_TAG-${run.key}")) {
                Text(stringResource(R.string.clock_again))
            }
        }
    }
}

internal fun Context.pastWords(run: PastRun): List<String> = when (run) {
    is PastRun.OfTimer -> listOfNotNull(
        getString(R.string.clock_past_length, resources.lengthWords(run.lengthMs)),
        run.tally?.let { getString(R.string.clock_past_took, resources.lengthWords(it.ranMs + it.pausedMs)) },
        run.tally?.pausedMs?.takeIf { it >= TimerLengths.SECOND_MS }?.let {
            getString(R.string.clock_past_paused, resources.lengthWords(it))
        },
        run.spareMs.takeIf { run.how == EndedHow.EARLY }?.let {
            getString(R.string.clock_finished_early, resources.lengthWords(it))
        },
    )
    is PastRun.OfStopwatch -> listOfNotNull(
        run.laps.takeIf { it > 0 }?.let { resources.getQuantityString(R.plurals.clock_past_laps, it, it) },
        lapWords(run.averageMs, run.quickestMs, run.slowestMs).ifEmpty { null },
    )
}

internal fun Context.lapWords(averageMs: Long?, quickestMs: Long?, slowestMs: Long?): String = listOfNotNull(
    quickestMs?.let { getString(R.string.clock_lap_quickest_was, stopwatchDigits(it)) },
    slowestMs?.let { getString(R.string.clock_lap_slowest_was, stopwatchDigits(it)) },
    averageMs?.let { getString(R.string.clock_lap_average, stopwatchDigits(it)) },
).joinToString(" · ")

@Composable
private fun rememberPastEmptier(clock: ClockController): (List<PastRun>) -> Unit {
    val told = stringResource(R.string.clock_past_emptied)
    return rememberRemoveWithUndo(
        offers = LocalSnackbarOffers.current,
        undoLabel = stringResource(R.string.clock_undo),
        tag = ClockController.TAG,
        duration = SnackbarDuration.Long,
        removedMessage = { _: List<PastRun> -> told },
        remove = { past: List<PastRun> ->
            past.takeUnless { clock.tell(ClockEvent.EmptyPast, "what ended lately").refused }
        },
        restore = { clock.tell(ClockEvent.PutBackPast(it), "undo") },
    )
}

@Composable
internal fun KeepStopwatch(clock: ClockController) {
    val telling = rememberTelling()
    val kept = stringResource(R.string.clock_stopwatch_kept)
    val already = stringResource(R.string.clock_stopwatch_kept_already)
    SmallButton(R.string.clock_stopwatch_keep, STOPWATCH_KEEP_TAG) {
        val refused = clock.tell(ClockEvent.KeepStopwatch, "the stopwatch").refused
        telling.wentWell(if (refused) already else kept, ClockController.TAG)
    }
}

private const val SHOWN_AT_FIRST = 3
internal const val PAST_TAG = "clock-past"
internal const val PAST_ALL_TAG = "clock-past-all"
internal const val PAST_AGAIN_TAG = "clock-past-again"
internal const val PAST_EMPTY_TAG = "clock-past-empty"
internal const val STOPWATCH_KEEP_TAG = "stopwatch-keep"
