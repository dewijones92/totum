package com.dewijones92.totum.ui.common

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType

/** For a PIN that another device shows. Done on the keyboard sends it, unless there is none yet. */
@Composable
internal fun PinField(
    pin: String,
    onPinChange: (String) -> Unit,
    onSubmit: () -> Unit,
    label: String,
    modifier: Modifier = Modifier,
) = OutlinedTextField(
    value = pin,
    onValueChange = { onPinChange(it.filter(Char::isDigit)) },
    label = { Text(label) },
    singleLine = true,
    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Done),
    keyboardActions = KeyboardActions(onDone = { if (pin.isNotBlank()) onSubmit() }),
    modifier = modifier.fillMaxWidth(),
)
