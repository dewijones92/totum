package com.dewijones92.totum.ui.queue

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.VolumeUp
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.dewijones92.totum.R
import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.data.targets.KeepAwake
import com.dewijones92.totum.data.targets.NoCaptions
import com.dewijones92.totum.data.targets.SwitchOffBox
import com.dewijones92.totum.data.targets.TargetAction
import com.dewijones92.totum.data.targets.TargetColours
import com.dewijones92.totum.data.targets.TargetControl
import com.dewijones92.totum.data.targets.TargetKind
import com.dewijones92.totum.data.targets.TargetPower
import com.dewijones92.totum.data.targets.TargetState
import com.dewijones92.totum.data.targets.VolumeWording
import com.dewijones92.totum.data.targets.connection
import com.dewijones92.totum.data.targets.noneBecause
import com.dewijones92.totum.data.targets.offersSwitchOff
import com.dewijones92.totum.data.targets.volumeWording
import com.dewijones92.totum.targets.TargetsRepository
import com.dewijones92.totum.ui.cast.SendingInFull
import com.dewijones92.totum.ui.common.LabelledCheckbox
import com.dewijones92.totum.ui.common.remoteHeadingWords
import com.dewijones92.totum.ui.family.OwnDeviceLines

@Composable
internal fun TargetStrip(
    targets: TargetsRepository,
    state: TargetState,
    colour: Color,
    switchOff: SwitchOffBox,
    onSwitchOff: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    actions: @Composable () -> Unit = {},
) {
    Surface(
        color = MaterialTheme.colorScheme.secondaryContainer,
        contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
        shape = RoundedCornerShape(STRIP_CORNER),
        modifier = modifier.fillMaxWidth().testTag(TARGET_STRIP_TAG),
    ) {
        Column(Modifier.padding(start = 12.dp, end = 4.dp, top = 4.dp, bottom = 4.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = stringResource(
                        R.string.target_heading_with_link,
                        remoteHeadingWords(state, stringResource(R.string.target_idle, state.target.label)),
                        state.connectionWords(),
                    ),
                    style = MaterialTheme.typography.labelLarge,
                    modifier = Modifier.weight(1f).testTag(REMOTE_HEADING_TAG),
                )
                actions()
            }
            SendingToATarget(state)
            state.captions.noneBecause?.let { NoCaptionsLine(it, state.target.label) }
            if (state.target.kind != TargetKind.OWN_DEVICE) TargetVolumeRow(targets, state, colour)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                TargetSwitchOffButton(targets, state)
                TargetColourButton(targets, state)
            }
            if (state.canSwitchOff) {
                LabelledCheckbox(
                    checked = switchOff.checked,
                    label = stringResource(R.string.target_sleep_switch_off, state.target.label),
                    onChange = onSwitchOff,
                )
            }
            if (state.sleep?.switchesOff == true) {
                Text(
                    stringResource(R.string.target_sleep_will_switch_off, state.target.label),
                    style = MaterialTheme.typography.bodySmall,
                )
            }
            TargetStatusLines(targets, state)
        }
    }
    LaunchedEffect(state.target.id, state.connection, state.power, state.volumeMode, state.keepAwake) {
        Diag.log(
            "targets",
            "dewidebug ${state.target.id}: player strip shows ${state.connection} power=${state.power} " +
                "volume=${state.volume}% wording=${state.volumeWording} linked=${state.linked} " +
                "keepAwake=${state.keepAwake} canSwitchOff=${state.canSwitchOff} " +
                "switchOffWhenTimerEnds=${switchOff.checked}",
        )
    }
    LaunchedEffect(state.target.id, switchOff, state.canSwitchOff) {
        Diag.log(
            "targets",
            "dewidebug ${state.target.id}: the switch-off-when-the-timer-ends box shows ticked=${switchOff.checked} " +
                "from ${switchOff.source.words} [shown=${state.canSwitchOff} timer=${state.sleep?.kind ?: "none"} " +
                "piSwitchesOff=${state.sleep?.switchesOff}]",
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun RemoteStatus(targets: TargetsRepository, state: TargetState, colour: Color) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp).testTag(REMOTE_CARD_TAG)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(HEADING_DOT).background(colour, CircleShape))
            val words = remoteHeadingWords(state, stringResource(R.string.target_idle, state.target.label))
            Text(
                text = stringResource(R.string.target_heading_with_link, words, state.connectionWords()),
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.padding(start = 8.dp).weight(1f).testTag(REMOTE_HEADING_TAG),
            )
            IconButton(onClick = { targets.command(state.target.id, TargetAction.STOP) }) {
                Icon(Icons.Filled.Stop, stringResource(R.string.target_stop))
            }
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            TargetSwitchOffButton(targets, state)
            TargetColourButton(targets, state)
        }
        TargetStatusLines(targets, state)
    }
    LaunchedEffect(state.target.id, state.connection, state.playing, state.current == null) {
        Diag.log(
            "targets",
            "dewidebug ${state.target.id}: queue page status shows ${state.connection} playing=${state.playing} " +
                "at=${state.at} of ${state.entries.size} power=${state.power} linked=${state.linked} " +
                "keepAwake=${state.keepAwake}",
        )
    }
}

@Composable
internal fun TargetStatusLines(targets: TargetsRepository, state: TargetState) {
    val note by targets.problem.collectAsStateWithLifecycle()
    val line = targets.troubleLine(state)
    if (state.target.kind == TargetKind.OWN_DEVICE) {
        OwnDeviceLines(targets, state)
    } else {
        TargetPowerLine(targets, state)
    }
    TargetKeepAwakeLine(state)
    CarriedOnLine(targets, state)
    if (line != null) Text(line, color = MaterialTheme.colorScheme.error)
    note?.takeIf { it != line }?.let { Text(it, color = MaterialTheme.colorScheme.error) }
}

/** What goes wrong there has a line of its own below. */
@Composable
private fun SendingToATarget(state: TargetState) {
    val sending = state.sending?.takeIf { state.current != null } ?: return
    SendingInFull(sending, paused = !state.playing && !state.starting, Modifier.padding(end = 8.dp))
}

@Composable
private fun NoCaptionsLine(why: NoCaptions, label: String) {
    val words = when (why) {
        NoCaptions.PICTURE_ONLY -> stringResource(R.string.no_captions_picture_only, label)
        NoCaptions.NONE_IN_THE_FILM -> stringResource(R.string.no_captions_none)
        NoCaptions.NOT_ANSWERED -> stringResource(R.string.no_captions_not_answered)
        NoCaptions.NOT_LISTED -> stringResource(R.string.no_captions_not_listed, label)
    }
    Text(words, style = MaterialTheme.typography.bodySmall, modifier = Modifier.testTag(NO_CAPTIONS_TAG))
}

@Composable
private fun TargetPowerLine(targets: TargetsRepository, state: TargetState) {
    when (state.power) {
        TargetPower.ON -> Unit
        TargetPower.ASLEEP -> if (state.switchedOnByHand) {
            Text(stringResource(R.string.target_asleep_by_hand, state.target.label))
        } else {
            TextButton(onClick = { targets.command(state.target.id, TargetAction.WAKE) }) {
                Text(stringResource(R.string.target_asleep_wake))
            }
        }
        TargetPower.WAKING -> Text(state.powerNote ?: stringResource(R.string.target_waking, state.target.label))
    }
}

@Composable
private fun TargetSwitchOffButton(targets: TargetsRepository, state: TargetState) {
    if (state.offersSwitchOff) {
        TextButton(onClick = { targets.switchOff(state.target.id) }) {
            Text(stringResource(R.string.target_switch_off))
        }
    }
}

@Composable
private fun TargetKeepAwakeLine(state: TargetState) {
    val line = when (state.keepAwake) {
        KeepAwake.KEPT -> R.string.target_keep_awake_kept
        KeepAwake.RECONNECTING -> R.string.target_keep_awake_reconnecting
        KeepAwake.OUTSIDE_WINDOW -> R.string.target_keep_awake_outside
        null -> null
    }
    if (line != null) Text(stringResource(line, state.target.label), style = MaterialTheme.typography.bodySmall)
}

@Composable
private fun TargetColourButton(targets: TargetsRepository, state: TargetState) {
    var open by remember { mutableStateOf(false) }
    val colours by targets.colours.collectAsStateWithLifecycle()
    val chosen by targets.colourChoices.collectAsStateWithLifecycle()
    Box {
        TextButton(onClick = { open = true }) { Text(stringResource(R.string.target_colour)) }
        TargetColourMenu(
            expanded = open,
            onDismiss = { open = false },
            label = state.target.label,
            current = TargetColours.of(colours, state.target.id),
            onPick = { targets.recolour(state.target.id, it) },
            onReset = if (state.target.id in chosen) ({ targets.resetColour(state.target.id) }) else null,
        )
    }
}

private fun VolumeWording.labelRes(): Int? = when (this) {
    VolumeWording.HARDWARE -> R.string.target_volume_label_speaker
    VolumeWording.SOFTWARE -> R.string.target_volume_label_software
    VolumeWording.PERCENT_ONLY -> null
}

private fun VolumeWording.reasonRes(): Int = when (this) {
    VolumeWording.HARDWARE -> R.string.target_volume_why_speaker
    VolumeWording.SOFTWARE -> R.string.target_volume_why_software
    VolumeWording.PERCENT_ONLY -> R.string.target_volume_why_unknown
}

@Composable
private fun TargetVolumeRow(targets: TargetsRepository, state: TargetState, colour: Color) {
    val id = state.target.id
    var volume by remember(state.volume) { mutableStateOf(state.volume?.toFloat()) }
    var why by remember { mutableStateOf(false) }
    val label = state.volumeWording.labelRes()
    val reason = state.volumeWording.reasonRes()
    val sliderName = stringResource(R.string.target_volume_slider)
    Row(verticalAlignment = Alignment.CenterVertically) {
        Icon(
            Icons.AutoMirrored.Outlined.VolumeUp,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Slider(
            value = volume ?: 0f,
            onValueChange = { volume = it },
            onValueChangeFinished = {
                volume?.let { targets.act(id, TargetControl(TargetAction.VOLUME, volume = it.toInt())) }
            },
            valueRange = 0f..VOLUME_MAX,
            colors = SliderDefaults.colors(
                thumbColor = colour,
                activeTrackColor = colour,
                inactiveTrackColor = MaterialTheme.colorScheme.surfaceContainerHighest,
            ),
            modifier = Modifier.weight(1f).padding(horizontal = 4.dp).semantics { contentDescription = sliderName },
        )
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier.semantics(mergeDescendants = true) {}.testTag(REMOTE_VOLUME_TAG),
        ) {
            Text(
                volume?.let { stringResource(R.string.target_volume_percent, it.toInt()) } ?: "—",
                style = MaterialTheme.typography.labelLarge,
            )
            label?.let { Text(stringResource(it), style = MaterialTheme.typography.labelSmall) }
        }
        IconButton(onClick = { why = true }) {
            Icon(Icons.Outlined.Info, stringResource(R.string.target_volume_why))
        }
    }
    if (why) {
        AlertDialog(
            onDismissRequest = { why = false },
            text = { Text(stringResource(reason)) },
            confirmButton = {
                TextButton(onClick = { why = false }) { Text(stringResource(R.string.target_volume_why_ok)) }
            },
        )
    }
    LaunchedEffect(id, state.volumeWording, state.volume) {
        Diag.log(
            "targets",
            "dewidebug $id: volume row shows ${state.volume ?: "no"}% with wording ${state.volumeWording} " +
                "(${if (label == null) "no label: the home server did not say whose volume it is" else "labelled"})",
        )
    }
}

const val TARGET_STRIP_TAG = "target-strip"
const val NO_CAPTIONS_TAG = "target-no-captions"
private const val VOLUME_MAX = 100f
private val STRIP_CORNER = 12.dp
private val HEADING_DOT = 12.dp
