package com.dewijones92.totum.clock

import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.dewijones92.totum.R
import kotlinx.coroutines.delay

@Composable
internal fun LengthSetter(lengthMs: Long, onChange: (Long) -> Unit, modifier: Modifier = Modifier) {
    val parts = TimeParts.of(lengthMs)
    Row(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
        modifier = modifier.fillMaxWidth(),
    ) {
        TimePart.entries.forEach { part ->
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(4.dp),
                modifier = Modifier.weight(1f),
            ) {
                val name = stringResource(part.words)
                Text(name, style = MaterialTheme.typography.labelLarge, textAlign = TextAlign.Center)
                StepButton("+", stringResource(R.string.clock_more, name), "$part-more") {
                    onChange(parts.stepped(part, 1).totalMs)
                }
                PartField(parts.of(part), name, "$SETTER_TAG-$part") { onChange(parts.with(part, it).totalMs) }
                StepButton("−", stringResource(R.string.clock_less, name), "$part-less") {
                    onChange(parts.stepped(part, -1).totalMs)
                }
            }
        }
    }
}

private val TimePart.words: Int
    get() = when (this) {
        TimePart.HOURS -> R.string.clock_hours
        TimePart.MINUTES -> R.string.clock_minutes
        TimePart.SECONDS -> R.string.clock_seconds
    }

@Composable
private fun PartField(value: Int, name: String, tag: String, onSet: (Int) -> Unit) {
    var typed by remember { mutableStateOf<String?>(null) }
    val focus = LocalFocusManager.current
    val style = MaterialTheme.typography.headlineMedium.copy(textAlign = TextAlign.Center, fontWeight = FontWeight.Bold)
    val shown = value.toString().padStart(2, '0')
    OutlinedTextField(
        value = typed?.takeIf { it.isEmpty() || it.toIntOrNull() == value } ?: shown,
        onValueChange = { text ->
            val digits = text.filter(Char::isDigit).takeLast(2)
            typed = digits
            digits.toIntOrNull()?.let(onSet)
        },
        placeholder = { Text(shown, style = style, modifier = Modifier.fillMaxWidth()) },
        textStyle = style,
        singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Done),
        keyboardActions = KeyboardActions(onDone = { focus.clearFocus() }),
        modifier = Modifier
            .fillMaxWidth()
            .testTag(tag)
            .semantics { contentDescription = name }
            .onFocusChanged { typed = if (it.isFocused) typed.orEmpty() else null },
    )
}

@Composable
private fun StepButton(sign: String, words: String, tag: String, onStep: () -> Unit) {
    val touches = remember { MutableInteractionSource() }
    val pressed by touches.collectIsPressedAsState()
    val step by rememberUpdatedState(onStep)
    var repeated by remember { mutableStateOf(false) }
    LaunchedEffect(pressed) {
        if (pressed) {
            repeated = false
            delay(REPEATS_AFTER_MS)
            while (true) {
                repeated = true
                step()
                delay(REPEAT_EVERY_MS)
            }
        }
    }
    FilledTonalButton(
        onClick = { if (repeated) repeated = false else step() },
        interactionSource = touches,
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .testTag("$SETTER_TAG-$tag")
            .semantics { contentDescription = words },
    ) { Text(sign, style = MaterialTheme.typography.headlineSmall) }
}

@Composable
internal fun LengthDialog(
    fromMs: Long,
    onDismiss: () -> Unit,
    title: Int = R.string.clock_set_to_title,
    onSet: (Long) -> Unit,
) {
    var lengthMs by rememberSaveable { mutableLongStateOf(fromMs) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(title)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) { LengthSetter(lengthMs, { lengthMs = it }) }
        },
        confirmButton = {
            TextButton(
                onClick = { onSet(lengthMs) },
                enabled = TimerLengths.allowed(lengthMs),
                modifier = Modifier.testTag(SET_IT_TAG),
            ) { Text(stringResource(R.string.clock_set)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.clock_cancel)) } },
    )
}

private const val REPEATS_AFTER_MS = 450L
private const val REPEAT_EVERY_MS = 90L
internal const val SETTER_TAG = "clock-setter"
internal const val SET_IT_TAG = "clock-set-it"
