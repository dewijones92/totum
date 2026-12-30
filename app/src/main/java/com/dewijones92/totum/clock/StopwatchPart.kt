package com.dewijones92.totum.clock

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.dewijones92.totum.R
import com.dewijones92.totum.ui.common.LocalSnackbarOffers
import com.dewijones92.totum.ui.common.rememberCopier
import com.dewijones92.totum.ui.common.rememberRemoveWithUndo
import com.dewijones92.totum.ui.common.rememberSharer

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun StopwatchPart(clock: ClockController, onBig: (BigOf) -> Unit) {
    val memory by clock.view.collectAsStateWithLifecycle()
    val stopwatch = memory.stopwatch
    val now by rememberNowOf(clock, BigOf.Stopwatch, timer = null, stopwatch)
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp),
        modifier = Modifier.fillMaxWidth().padding(16.dp),
    ) {
        Text(
            stopwatchDigits(stopwatch.ranMs(now)),
            style = MaterialTheme.typography.displayLarge.copy(fontFeatureSettings = "tnum"),
            fontWeight = FontWeight.Black,
            textAlign = TextAlign.Center,
            modifier = Modifier.testTag(STOPWATCH_DIGITS_TAG),
        )
        if (stopwatch.overARestart) Text(stringResource(R.string.clock_over_a_restart), textAlign = TextAlign.Center)
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterHorizontally),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            StopwatchControls(stopwatch, clock)
            SmallButton(R.string.clock_show_big, SHOW_BIG_TAG) { onBig(BigOf.Stopwatch) }
        }
        if (stopwatch.laps.isNotEmpty()) Laps(stopwatch, clock)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Laps(stopwatch: Stopwatch, clock: ClockController) {
    val copy = rememberCopier()
    val share = rememberSharer()
    val what = stringResource(R.string.clock_laps)
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterHorizontally),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        SmallButton(R.string.clock_laps_copy, "stopwatch-copy") { copy(lapsAsText(stopwatch, clock.now()), what) }
        SmallButton(R.string.clock_laps_share, "stopwatch-share") { share(lapsAsText(stopwatch, clock.now()), what) }
    }
    val facts = stopwatch.lapFacts
    facts?.let {
        Text(
            stringResource(R.string.clock_lap_average, stopwatchDigits(it.averageMs)),
            style = MaterialTheme.typography.titleMedium,
            modifier = Modifier.testTag(LAP_AVERAGE_TAG),
        )
    }
    stopwatch.laps.asReversed().forEach { lap ->
        val mark = when (lap.number) {
            facts?.quickest?.number -> stringResource(R.string.clock_lap_quickest)
            facts?.slowest?.number -> stringResource(R.string.clock_lap_slowest)
            else -> null
        }
        Text(
            listOfNotNull(lapWords(lap), mark).joinToString(" · "),
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold.takeIf { mark != null },
            textAlign = TextAlign.Center,
            modifier = Modifier.testTag("$LAP_TAG-${lap.number}"),
        )
    }
}

@Composable
internal fun ResetStopwatch(stopwatch: Stopwatch, clock: ClockController) {
    val told = stringResource(R.string.clock_stopwatch_reset_done)
    val reset = rememberRemoveWithUndo(
        offers = LocalSnackbarOffers.current,
        undoLabel = stringResource(R.string.clock_undo),
        tag = ClockController.TAG,
        duration = SnackbarDuration.Long,
        removedMessage = { _: Stopwatch -> told },
        remove = { before: Stopwatch ->
            before.takeUnless { clock.tell(ClockEvent.OnStopwatch(StopwatchAsk.RESET), "the stopwatch").refused }
        },
        restore = { clock.tell(ClockEvent.PutBackStopwatch(it), "undo") },
    )
    SmallButton(R.string.clock_reset, "stopwatch-reset") { reset(stopwatch) }
}

internal const val LAP_TAG = "stopwatch-lap-line"
internal const val LAP_AVERAGE_TAG = "stopwatch-lap-average"
internal const val STOPWATCH_DIGITS_TAG = "stopwatch-digits"
