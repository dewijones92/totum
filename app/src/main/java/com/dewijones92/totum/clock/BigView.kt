package com.dewijones92.totum.clock

import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.dewijones92.totum.R
import com.dewijones92.totum.reminders.kit.HoldBrightness
import com.dewijones92.totum.reminders.kit.HoldScreen
import com.dewijones92.totum.tell.Teller
import com.dewijones92.totum.theme.TotumTheme
import com.dewijones92.totum.ui.common.AlsoHeld
import com.dewijones92.totum.ui.common.MessagesHereOutsideTheShell
import com.dewijones92.totum.ui.common.PadlockControls
import com.dewijones92.totum.ui.common.PadlockStage
import com.dewijones92.totum.ui.common.rememberPadlockControls
import com.dewijones92.totum.ui.player.FullscreenEffect

class BigDoors(val open: (BigOf?) -> Unit, val soundASign: () -> Unit = {})

internal class BigScene(
    val big: BigOf,
    val memory: ClockMemory,
    val now: State<Reading>,
    val lock: PadlockControls,
    val sounding: Set<String>,
) {
    val timer: ClockTimer? get() = (big as? BigOf.Timer)?.let { memory.timer(it.id) }
    val ready: ReadyTimer? get() = (big as? BigOf.Ready)?.let { memory.readyTimer(it.readyId) }
    val locked: Boolean get() = lock.locked
}

@Composable
internal fun BigView(big: BigOf, clock: ClockController, doors: BigDoors, teller: Teller? = null) {
    val memory by clock.view.collectAsStateWithLifecycle()
    val sounding by clock.sounding.collectAsStateWithLifecycle()
    val lock = rememberPadlockControls(clock.padlock)
    val timer = (big as? BigOf.Timer)?.let { memory.timer(it.id) }
    val now = rememberNowOf(clock, big, timer, memory.stopwatch)
    val scene = BigScene(big, memory, now, lock, sounding)
    TotumTheme(darkTheme = memory.choices.dim || isSystemInDarkTheme()) {
        FullscreenEffect(active = true, lockLandscape = false)
        CareForTheScreen(scene)
        MessagesHereOutsideTheShell(teller, Modifier.fillMaxSize()) {
            Surface(Modifier.fillMaxSize()) {
                PadlockStage(
                    lock = lock,
                    holdLocks = "a 3-second hold on the big clock",
                    hideControls = {},
                    modifier = Modifier.fillMaxSize().testTag(BIG_VIEW_TAG).stopsTheSound(clock, scene),
                    wayOutStays = timer?.ended == true,
                    alsoHeld = timer?.takeUnless { it.ended }?.let { heldToPause(it, clock) },
                ) {
                    BigLayout(scene, clock, doors)
                }
            }
        }
    }
}

@Composable
private fun heldToPause(timer: ClockTimer, clock: ClockController) = AlsoHeld(
    icon = if (timer.running) Icons.Filled.Pause else Icons.Filled.PlayArrow,
    name = stringResource(if (timer.running) R.string.clock_tap_pauses else R.string.clock_tap_goes_on),
    holding = if (timer.running) R.string.clock_holding_pause else R.string.clock_holding_go_on,
    tag = HELD_PAUSE_TAG,
) { clock.heldUnderThePadlock(timer.id) }

@Composable
private fun CareForTheScreen(scene: BigScene) {
    val choices = scene.memory.choices
    val end = scene.timer?.state as? TimerState.Ended
    val ask by remember(choices.keepScreenOn, scene.locked, end, scene.now) {
        derivedStateOf { screenAsk(choices.keepScreenOn, scene.locked, end?.sinceMs(scene.now.value)) }
    }
    val does = if (ask.on) "keeps the screen on" else "lets the screen sleep"
    HoldScreen(
        keepOn = ask.on,
        tag = ClockController.TAG,
        entered = "dewidebug the big clock view $does: ${ask.reason}",
        left = "dewidebug the big clock view no longer decides about the screen",
    )
    HoldBrightness(DIM_LEVEL.takeIf { choices.dim && end == null }, ClockController.TAG)
}

@Composable
private fun Modifier.stopsTheSound(clock: ClockController, scene: BigScene): Modifier {
    val quiet = remember { MutableInteractionSource() }
    val words = stringResource(R.string.clock_stop_sound)
    if (scene.sounding.isEmpty() || scene.locked) return this
    return clickable(interactionSource = quiet, indication = null, onClickLabel = words) {
        clock.quietAll("a tap on the big view")
    }
}

private const val DIM_LEVEL = 0.05f
internal const val HELD_PAUSE_TAG = "clock-held-pause"
internal const val BIG_VIEW_TAG = "clock-big-view"
