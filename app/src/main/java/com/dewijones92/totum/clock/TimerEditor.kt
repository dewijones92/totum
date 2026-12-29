package com.dewijones92.totum.clock

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.dewijones92.totum.R

@Composable
internal fun TimerEditor(
    title: Int,
    face: Face,
    lengthMs: Long,
    onDismiss: () -> Unit,
    onSave: (Face, Long) -> Boolean,
) {
    var name by rememberSaveable { mutableStateOf(face.name) }
    var emoji by rememberSaveable { mutableStateOf(face.emoji) }
    var chosenMs by rememberSaveable { mutableLongStateOf(lengthMs) }
    var refused by rememberSaveable { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(title)) },
        text = {
            Column(
                verticalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier.verticalScroll(rememberScrollState()),
            ) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it.take(Face.MAX_NAME) },
                    label = { Text(stringResource(R.string.clock_timer_name)) },
                    modifier = Modifier.fillMaxWidth().testTag(NAME_TAG),
                )
                EmojiChoice(emoji) { emoji = it }
                LengthSetter(chosenMs, { chosenMs = it })
                if (refused) {
                    Text(
                        stringResource(R.string.clock_not_kept, ClockMachine.MOST_READY),
                        color = MaterialTheme.colorScheme.error,
                        modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                    )
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = { refused = !onSave(Face(name, emoji), chosenMs) },
                enabled = TimerLengths.allowed(chosenMs),
                modifier = Modifier.testTag(SAVE_TAG),
            ) { Text(stringResource(R.string.clock_save)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.clock_cancel)) } },
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun EmojiChoice(chosen: String, onChoose: (String) -> Unit) {
    OutlinedTextField(
        value = chosen,
        onValueChange = onChoose,
        label = { Text(stringResource(R.string.clock_timer_emoji)) },
        singleLine = true,
        modifier = Modifier.fillMaxWidth(),
    )
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        EMOJIS.forEach { emoji ->
            FilterChip(
                selected = emoji == chosen,
                onClick = { onChoose(emoji) },
                label = { Text(emoji, style = MaterialTheme.typography.titleLarge) },
            )
        }
    }
}

private val EMOJIS =
    "🍽️ 🥣 🥪 🥚 🍝 ☕ 🪥 🛁 👟 🧹 📖 🧩 🎨 🎲 🎹 🏃 🧘 😴 🚗 ⏳".split(" ")
internal const val NAME_TAG = "clock-timer-name"
internal const val SAVE_TAG = "clock-timer-save"
