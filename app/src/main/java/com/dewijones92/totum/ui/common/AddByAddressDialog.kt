package com.dewijones92.totum.ui.common

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.dewijones92.totum.R

internal sealed interface Adding {
    data object NotYet : Adding
    data object UnderWay : Adding
    data object Done : Adding
    data class Failed(@param:StringRes val why: Int) : Adding
}

/** Follows a show or a channel by its web address. It closes itself once that is done. */
@Composable
internal fun AddByAddressDialog(
    @StringRes title: Int,
    @StringRes label: Int,
    adding: Adding,
    onAdd: (String) -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var address by rememberSaveable { mutableStateOf("") }
    val mayAdd = adding != Adding.UnderWay

    LaunchedEffect(adding) {
        if (adding == Adding.Done) onDismiss()
    }

    AlertDialog(
        modifier = modifier,
        onDismissRequest = onDismiss,
        title = { Text(stringResource(title)) },
        text = {
            Column {
                OutlinedTextField(
                    value = address,
                    onValueChange = { address = it },
                    label = { Text(stringResource(label)) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = { if (mayAdd) onAdd(address) }),
                    modifier = Modifier.fillMaxWidth(),
                )
                HowItGoes(adding)
            }
        },
        confirmButton = {
            TextButton(onClick = { onAdd(address) }, enabled = mayAdd) { Text(stringResource(R.string.subscribe)) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) }
        },
    )
}

@Composable
private fun HowItGoes(adding: Adding) = when (adding) {
    is Adding.Failed -> Text(
        text = stringResource(adding.why),
        color = MaterialTheme.colorScheme.error,
        style = MaterialTheme.typography.bodySmall,
        modifier = Modifier.padding(top = 8.dp),
    )
    Adding.UnderWay -> CircularProgressIndicator(modifier = Modifier.padding(top = 8.dp).size(20.dp))
    Adding.NotYet, Adding.Done -> Unit
}
