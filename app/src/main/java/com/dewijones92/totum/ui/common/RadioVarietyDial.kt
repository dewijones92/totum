package com.dewijones92.totum.ui.common

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.dewijones92.totum.R
import com.dewijones92.totum.data.radio.RadioVariety

internal const val RADIO_VARIETY_TAG = "radio-variety"

internal fun radioVarietyTag(variety: RadioVariety): String = "$RADIO_VARIETY_TAG-${variety.diagName}"

private class VarietyWords(val label: Int, val spoken: Int, val explained: Int)

private fun wordsFor(variety: RadioVariety): VarietyWords = when (variety) {
    RadioVariety.FAMILIAR -> VarietyWords(
        R.string.radio_variety_familiar,
        R.string.radio_variety_familiar_spoken,
        R.string.radio_variety_familiar_explained,
    )
    RadioVariety.BALANCED -> VarietyWords(
        R.string.radio_variety_balanced,
        R.string.radio_variety_balanced_spoken,
        R.string.radio_variety_balanced_explained,
    )
    RadioVariety.ADVENTUROUS -> VarietyWords(
        R.string.radio_variety_adventurous,
        R.string.radio_variety_adventurous_spoken,
        R.string.radio_variety_adventurous_explained,
    )
}

@Composable
internal fun RadioVarietyDial(chosen: RadioVariety, onChoose: (RadioVariety) -> Unit, modifier: Modifier = Modifier) {
    Column(modifier.fillMaxWidth().selectableGroup().testTag(RADIO_VARIETY_TAG)) {
        Text(stringResource(R.string.radio_variety_title), style = MaterialTheme.typography.titleSmall)
        RadioVariety.entries.forEach { variety ->
            VarietyStop(wordsFor(variety), variety == chosen, Modifier.testTag(radioVarietyTag(variety))) {
                onChoose(variety)
            }
        }
    }
}

@Composable
private fun VarietyStop(words: VarietyWords, chosen: Boolean, modifier: Modifier, onChoose: () -> Unit) {
    val explained = stringResource(words.explained)
    val spoken = "${stringResource(words.spoken)}. $explained"
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = modifier
            .fillMaxWidth()
            .selectable(selected = chosen, role = Role.RadioButton, onClick = onChoose)
            .semantics { contentDescription = spoken }
            .padding(vertical = 8.dp),
    ) {
        RadioButton(selected = chosen, onClick = null)
        Column(Modifier.padding(start = 12.dp)) {
            Text(stringResource(words.label), style = MaterialTheme.typography.bodyLarge)
            Text(
                explained,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}
