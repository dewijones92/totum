package com.dewijones92.totum.reminders.kit

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimeInput
import androidx.compose.material3.TimePicker
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.saveable.LocalSaveableStateRegistry
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.dewijones92.totum.R
import java.time.LocalTime

@Composable
fun TimePickDialog(title: String, initial: LocalTime, onPick: (LocalTime) -> Unit, onDismiss: () -> Unit) {
    val picked = rememberPickedTime(initial)
    val typed = picked.shown?.takeIf { picked.typing }?.toString()
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = { TimeDial(picked) },
        confirmButton = {
            TextButton(
                enabled = picked.shown != null,
                onClick = { picked.take(onPick) },
                modifier = Modifier.testTag("time-picker-ok")
            ) {
                Text(typed?.let { stringResource(R.string.time_picker_ok, it) } ?: stringResource(R.string.ok))
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TimeDial(picked: PickedTime) {
    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (picked.typing) {
            TypedFields(picked)
        } else {
            TimePicker(picked.dial, modifier = Modifier.testTag("time-picker"))
        }
        TextButton(onClick = picked::switchBetweenDialAndTyping, modifier = Modifier.testTag("time-picker-mode")) {
            Text(stringResource(if (picked.typing) R.string.time_picker_dial else R.string.time_picker_type))
        }
    }
}

/**
 * Over a rotation the fields would keep their text and the time picker only its last valid time, so a 25 would come
 * back beside another hour. With nothing to save into, the fields start again from the time.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TypedFields(picked: PickedTime) {
    CompositionLocalProvider(LocalSaveableStateRegistry provides null) {
        TimeInput(picked.dial, modifier = Modifier.testTag("time-input"))
    }
}
