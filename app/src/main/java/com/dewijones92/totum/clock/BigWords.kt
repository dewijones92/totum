package com.dewijones92.totum.clock

import android.text.format.DateFormat
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.material3.AssistChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.dewijones92.totum.R
import com.dewijones92.totum.common.Diag
import kotlinx.coroutines.delay
import java.util.Date

@Composable
internal fun BigWords(scene: BigScene, wide: Dp, high: Dp, modifier: Modifier) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp),
        modifier = modifier,
    ) {
        val timer = scene.timer
        val ready = scene.ready
        when {
            timer?.ended == true -> EndWords(scene, timer)
            timer != null -> {
                Title(LocalResources.current.title(timer.face, timer.lengthMs))
                BigDigits(wide, high * DIGITS_BY_DISC) { countdownDigits(timer.leftMs(scene.now.value)) }
                HowItStands(scene, timer)
            }
            ready != null -> {
                Title(LocalResources.current.title(ready.face, ready.lengthMs))
                BigDigits(wide, high * DIGITS_BY_DISC) { countdownDigits(ready.lengthMs) }
            }
            scene.big == BigOf.Stopwatch -> {
                val stopwatch = scene.memory.stopwatch
                BigDigits(wide, high * DIGITS_ALONE) { stopwatchDigits(stopwatch.ranMs(scene.now.value)) }
                stopwatch.laps.lastOrNull()?.let { Title(lapWords(it)) }
            }
            else -> TimeAndDate(scene, wide, high)
        }
        if (scene.locked && timer?.ended != true) Title(stringResource(R.string.clock_locked_line))
    }
}

@Composable
private fun HowItStands(scene: BigScene, timer: ClockTimer) {
    val context = LocalContext.current
    if (!timer.running) {
        val paused by remember(timer, scene.now, context) {
            derivedStateOf { context.pausedWords(timer, scene.now.value) }
        }
        Text(
            paused,
            style = MaterialTheme.typography.headlineMedium,
            fontWeight = FontWeight.Bold,
            textAlign = TextAlign.Center,
            modifier = Modifier.testTag(PAUSED_WORDS_TAG),
        )
    }
    val ends by remember(timer, scene.now, context) { derivedStateOf { context.endWords(timer, scene.now.value) } }
    Small(ends, ENDS_AT_TAG)
}

@Composable
private fun Small(words: String, tag: String) = Text(
    words,
    style = MaterialTheme.typography.titleMedium,
    textAlign = TextAlign.Center,
    modifier = Modifier.testTag(tag),
)

@Composable
private fun EndWords(scene: BigScene, timer: ClockTimer) {
    val context = LocalContext.current
    val end = timer.state as? TimerState.Ended ?: return
    Text(
        context.endedWords(end),
        style = MaterialTheme.typography.displaySmall,
        fontWeight = FontWeight.Black,
        textAlign = TextAlign.Center,
        modifier = Modifier.testTag(ENDED_WORDS_TAG).semantics { liveRegion = LiveRegionMode.Polite },
    )
    Title(LocalResources.current.title(timer.face, timer.lengthMs))
    val ago by remember(end, scene.now, context) { derivedStateOf { context.agoWords(end.sinceMs(scene.now.value)) } }
    Small(ago, AGO_TAG)
    if (scene.sounding.isNotEmpty()) {
        val how = if (scene.locked) R.string.clock_stop_sound_locked else R.string.clock_stop_sound_hint
        Small(stringResource(how), STOP_HINT_TAG)
    }
}

@Composable
private fun TimeAndDate(scene: BigScene, wide: Dp, high: Dp) {
    val context = LocalContext.current
    val locale = LocalConfiguration.current.locales[0]
    BigDigits(wide, high * DIGITS_ALONE) { context.atTime(scene.now.value.wallMs) }
    val date by remember(locale, scene.now) {
        derivedStateOf {
            val pattern = DateFormat.getBestDateTimePattern(locale, "EEEEdMMMMyyyy")
            DateFormat.format(pattern, Date(scene.now.value.wallMs)).toString()
        }
    }
    Text(date, style = MaterialTheme.typography.headlineMedium, textAlign = TextAlign.Center)
}

@Composable
internal fun BigDigits(wide: Dp, high: Dp, text: () -> String) {
    val shown by remember(text) { derivedStateOf(text) }
    val fits = wide / (shown.length * WIDTH_OF_A_DIGIT)
    val letters = with(LocalDensity.current) { minOf(high, fits, DIGITS_AT_MOST).toSp() }
    Text(
        shown,
        style = MaterialTheme.typography.displayLarge.copy(
            fontSize = letters,
            lineHeight = letters,
            fontFeatureSettings = "tnum",
        ),
        fontWeight = FontWeight.Black,
        textAlign = TextAlign.Center,
        modifier = Modifier.testTag(BIG_DIGITS_TAG),
    )
}

@Composable
internal fun lapWords(lap: Lap): String =
    stringResource(R.string.clock_lap_line, lap.number, stopwatchDigits(lap.lengthMs), stopwatchDigits(lap.endMs))

@Composable
private fun Title(words: String) {
    Text(words, style = MaterialTheme.typography.headlineSmall, textAlign = TextAlign.Center)
}

@Composable
internal fun SignWords(scene: BigScene, soundIt: () -> Unit) {
    val timer = scene.timer?.takeIf { it.running } ?: return
    val choices = scene.memory.choices
    var sign by remember(timer.id) { mutableStateOf<Sign?>(null) }
    LaunchedEffect(timer, choices, scene.now) {
        var before = timer.leftMs(scene.now.value)
        snapshotFlow { timer.leftMs(scene.now.value) }.collect { left ->
            val passed = signBetween(timer.fullMs, before, left, choices).takeIf { before - left <= SEEN_LIVE_MS }
            before = left
            if (passed != null) {
                Diag.log(ClockController.TAG, "dewidebug clock sign $passed for ${timer.id} with ${left}ms left")
                sign = passed
                soundIt()
            }
        }
    }
    LaunchedEffect(sign) {
        if (sign != null) {
            delay(SIGN_STAYS_MS)
            sign = null
        }
    }
    sign?.let {
        Text(
            when (it) {
                Sign.HalfWay -> stringResource(R.string.clock_sign_half)
                is Sign.MinutesLeft -> pluralStringResource(R.plurals.clock_sign_minutes, it.minutes, it.minutes)
            },
            style = MaterialTheme.typography.headlineSmall,
            textAlign = TextAlign.Center,
            modifier = Modifier.testTag(SIGN_TAG).semantics { liveRegion = LiveRegionMode.Polite },
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun OtherTimers(scene: BigScene, doors: BigDoors) {
    val others = scene.memory.timers.filterNot { it.id == scene.timer?.id }
    if (others.isEmpty()) return
    val resources = LocalResources.current
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        others.forEach { timer ->
            val left by remember(timer, scene.now) { derivedStateOf { countdownDigits(timer.leftMs(scene.now.value)) } }
            val state = if (timer.ended) stringResource(R.string.clock_time_is_up) else left
            AssistChip(
                onClick = { doors.open(BigOf.Timer(timer.id)) },
                enabled = !scene.locked,
                label = { Text("${resources.title(timer.face, timer.lengthMs)} · $state") },
                modifier = Modifier.testTag("$OTHER_TIMER_TAG-${timer.id}"),
            )
        }
    }
}

internal const val BIG_DIGITS_TAG = "clock-big-digits"
internal const val ENDED_WORDS_TAG = "clock-ended-words"
internal const val PAUSED_WORDS_TAG = "clock-paused-words"
internal const val ENDS_AT_TAG = "clock-ends-at"
internal const val AGO_TAG = "clock-ago"
internal const val STOP_HINT_TAG = "clock-stop-hint"
internal const val SIGN_TAG = "clock-sign"
internal const val OTHER_TIMER_TAG = "clock-other"
private const val DIGITS_BY_DISC = 0.3f
private const val DIGITS_ALONE = 0.5f
private const val WIDTH_OF_A_DIGIT = 0.64f
private const val SIGN_STAYS_MS = 10_000L
private const val SEEN_LIVE_MS = 3_000L
private val DIGITS_AT_MOST = 260.dp
