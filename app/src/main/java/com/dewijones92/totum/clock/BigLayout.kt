package com.dewijones92.totum.clock

import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.dewijones92.totum.R

@Composable
internal fun BigLayout(scene: BigScene, clock: ClockController, doors: BigDoors) {
    val trouble = rememberEndSoundTrouble()
    val drift = Modifier.drifting(scene.now)
    BoxWithConstraints(Modifier.fillMaxSize().safeDrawingPadding(), contentAlignment = Alignment.Center) {
        val height = maxHeight
        val hasPicture = scene.big is BigOf.Timer || scene.big is BigOf.Ready
        if (maxWidth > maxHeight && hasPicture) {
            val across = minOf(height - INSET * 2, maxWidth * SIDEWAYS_SHARE)
            val beside = maxWidth - across - INSET * GAPS_SIDEWAYS
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(INSET, Alignment.CenterHorizontally),
                modifier = Modifier.fillMaxSize().padding(horizontal = INSET),
            ) {
                BigPicture(scene, clock, drift.size(across))
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(GAP, Alignment.CenterVertically),
                    modifier = Modifier.weight(1f).heightIn(min = height).verticalScroll(rememberScrollState()),
                ) {
                    Around(scene, clock, doors, trouble) { BigWords(scene, beside, across, drift) }
                }
            }
        } else {
            val share = if (scene.locked) LOCKED_SHARE else UPRIGHT_SHARE
            val across = minOf(maxWidth - INSET * 2, height * share)
            val wide = maxWidth - INSET * 2
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(GAP, Alignment.CenterVertically),
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = height)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = INSET),
            ) {
                Around(scene, clock, doors, trouble) {
                    if (hasPicture) BigPicture(scene, clock, drift.size(across))
                    BigWords(scene, wide, if (hasPicture) across else height, drift)
                }
            }
        }
    }
}

@Composable
private fun ColumnScope.Around(
    scene: BigScene,
    clock: ClockController,
    doors: BigDoors,
    trouble: EndSoundTrouble?,
    middle: @Composable ColumnScope.() -> Unit,
) {
    middle()
    SignWords(scene, doors.soundASign)
    if (!scene.locked) BigControls(scene, clock, doors)
    OtherTimers(scene, doors)
    if (!scene.locked && trouble != null && scene.timer?.ended != true) TroubleLine(scene, trouble)
    if (!scene.locked) BigSwitches(scene, clock, doors)
}

@Composable
private fun BigPicture(scene: BigScene, clock: ClockController, modifier: Modifier) {
    val timer = scene.timer
    val ready = scene.ready
    when {
        timer?.ended == true -> SmilingSun(modifier)
        timer != null -> {
            val still = scene.locked || scene.sounding.isNotEmpty()
            val taps = if (still) Modifier else Modifier.pausesOnATap(timer, clock)
            ShrinkingDisc(timer, scene.now, modifier.then(taps).testTag(DISC_TAG), paused = !timer.running)
        }
        ready != null -> ShrinkingDisc(remember(ready) { ready.asIfPaused() }, scene.now, modifier)
    }
}

@Composable
private fun Modifier.pausesOnATap(timer: ClockTimer, clock: ClockController): Modifier {
    val words = stringResource(if (timer.running) R.string.clock_tap_pauses else R.string.clock_tap_goes_on)
    val ask = if (timer.running) TimerAsk.Pause else TimerAsk.GoOn
    val now by rememberUpdatedState { clock.tell(ClockEvent.Timer(timer.id, ask), "a tap on the disc") }
    return semantics {
        role = Role.Button
        onClick(words) {
            now()
            true
        }
    }.pointerInput(Unit) { detectTapGestures(onLongPress = {}, onTap = { now() }) }
}

private fun ReadyTimer.asIfPaused() = ClockTimer(id, face, lengthMs, TimerState.Paused(lengthMs, lengthMs), id)

@Composable
private fun Modifier.drifting(now: State<Reading>): Modifier {
    val drift by remember(now) { derivedStateOf { driftAt(now.value.wallMs) } }
    return graphicsLayer {
        translationX = drift.x * DRIFT_STEP.toPx()
        translationY = drift.y * DRIFT_STEP.toPx()
    }
}

internal const val DISC_TAG = "clock-disc"
private val INSET = 24.dp
private val GAP = 16.dp
private val DRIFT_STEP = 5.dp
private const val GAPS_SIDEWAYS = 3
private const val SIDEWAYS_SHARE = 0.55f
private const val UPRIGHT_SHARE = 0.5f
private const val LOCKED_SHARE = 0.66f
