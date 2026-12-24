package com.dewijones92.totum.ui.common

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectable
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.dewijones92.totum.pins.Pin
import com.dewijones92.totum.pins.titleThrough

@Composable
internal fun ChoiceRow(
    selected: Boolean,
    title: String,
    onSelect: () -> Unit,
    modifier: Modifier = Modifier,
    inset: Dp = 16.dp,
    more: @Composable () -> Unit = {},
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        modifier = modifier
            .fillMaxWidth()
            .selectable(selected = selected, onClick = onSelect, role = Role.RadioButton)
            .padding(horizontal = inset, vertical = 8.dp),
    ) {
        RadioButton(selected = selected, onClick = null)
        Column(Modifier.weight(1f)) {
            Text(text = title, style = MaterialTheme.typography.bodyLarge)
            more()
        }
    }
}

/** One pin to pick from a list of them, saying what its card says. */
@Composable
internal fun PinChoiceRow(pin: Pin, selected: Boolean, inset: Dp = 16.dp, onSelect: () -> Unit) {
    ChoiceRow(
        selected = selected,
        title = pin.titleThrough(LocalItemShield.current),
        onSelect = onSelect,
        modifier = Modifier.testTag(pinChoiceTag(pin.key)),
        inset = inset,
    ) {
        Text(
            text = stringResource(pin.kindWords()),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        PinFacts(pin, ShownOn.PICKER, kindInWords = true)
    }
}

fun pinChoiceTag(key: String): String = "pin-choice:$key"
