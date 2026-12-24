package com.dewijones92.totum.ui.common

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import com.dewijones92.totum.R
import com.dewijones92.totum.data.queue.PlayPlacement
import com.dewijones92.totum.data.radio.RadioVariety
import com.dewijones92.totum.queue.PlacementChooser

const val PLACEMENT_CHOICE_TAG = "placement-choice"
const val PLACEMENT_NOW_TAG = "placement-now"
const val PLACEMENT_AFTER_TAG = "placement-after"
const val PLACEMENT_END_TAG = "placement-end"
const val INCLUDE_SHORTS_TAG = "placement-include-shorts"

internal fun PlayPlacement.tag(): String = when (this) {
    PlayPlacement.NOW -> PLACEMENT_NOW_TAG
    PlayPlacement.AFTER_CURRENT -> PLACEMENT_AFTER_TAG
    PlayPlacement.END -> PLACEMENT_END_TAG
}

@Composable
internal fun PlayPlacement.label(): String = stringResource(
    when (this) {
        PlayPlacement.NOW -> R.string.placement_now
        PlayPlacement.AFTER_CURRENT -> R.string.placement_after
        PlayPlacement.END -> R.string.placement_end
    },
)

@Composable
internal fun PlayPlacement.spokenLabel(): String = stringResource(
    when (this) {
        PlayPlacement.NOW -> R.string.placement_now_spoken
        PlayPlacement.AFTER_CURRENT -> R.string.placement_after_spoken
        PlayPlacement.END -> R.string.placement_end_spoken
    },
)

@Composable
internal fun PlacementChoiceAsk(chooser: PlacementChooser) {
    var asking by remember { mutableStateOf<PlacementChooser.Ask?>(null) }
    LaunchedEffect(chooser) { chooser.asks.collect { asking = it } }
    val ask = asking ?: return
    PlacementChoiceDialog(
        ask = ask,
        randomStartsDefault = chooser.rememberedRandomStarts,
        includeShortsDefault = chooser.rememberedIncludeShorts,
        varietyDefault = chooser.rememberedVariety,
        onDismiss = {
            asking = null
            chooser.dismissed(ask)
        },
        onPick = { placement, randomStarts, includeShorts, variety ->
            asking = null
            chooser.choose(ask, placement, randomStarts, includeShorts, variety)
        },
    )
}

@Composable
internal fun PlacementChoiceDialog(
    ask: PlacementChooser.Ask,
    randomStartsDefault: Boolean,
    includeShortsDefault: Boolean,
    varietyDefault: RadioVariety,
    onDismiss: () -> Unit,
    onPick: (PlayPlacement, Boolean, Boolean, RadioVariety) -> Unit,
) {
    var randomStarts by remember(ask) { mutableStateOf(randomStartsDefault) }
    var includeShorts by remember(ask) { mutableStateOf(includeShortsDefault) }
    var variety by remember(ask) { mutableStateOf(varietyDefault) }
    AlertDialog(
        onDismissRequest = onDismiss,
        modifier = Modifier.testTag(PLACEMENT_CHOICE_TAG),
        title = { Text(stringResource(R.string.placement_ask_title, ask.title)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                ask.count?.let { Text(pluralStringResource(R.plurals.placement_ask_count, it, it)) }
                if (ask.shuffles) RandomStartsCheckbox(randomStarts) { randomStarts = it }
                if (ask.offersShorts) IncludeShortsCheckbox(includeShorts) { includeShorts = it }
                if (ask.offersVariety) {
                    RadioVarietyDial(variety, { variety = it }, Modifier.padding(bottom = 8.dp))
                }
                PlayPlacement.entries.forEach { placement ->
                    PlacementButton(placement, placement == ask.remembered) {
                        onPick(placement, randomStarts, includeShorts, variety)
                    }
                }
                Text(
                    stringResource(R.string.placement_last_chosen_hint),
                    modifier = Modifier.padding(top = 8.dp),
                )
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}

@Composable
private fun IncludeShortsCheckbox(checked: Boolean, onChange: (Boolean) -> Unit) {
    LabelledCheckbox(
        checked,
        stringResource(R.string.placement_include_shorts),
        Modifier.testTag(INCLUDE_SHORTS_TAG),
        onChange,
    )
}

@Composable
private fun PlacementButton(placement: PlayPlacement, remembered: Boolean, onClick: () -> Unit) {
    val spoken = placement.spokenLabel()
    val lastChosen = stringResource(R.string.placement_last_chosen_state)
    val modifier = Modifier
        .fillMaxWidth()
        .padding(vertical = 2.dp)
        .testTag(placement.tag())
        .semantics {
            contentDescription = spoken
            if (remembered) stateDescription = lastChosen
        }
    if (remembered) {
        FilledTonalButton(onClick = onClick, modifier = modifier) { Text(placement.label()) }
    } else {
        OutlinedButton(onClick = onClick, modifier = modifier) { Text(placement.label()) }
    }
}
