package com.dewijones92.totum.ui.cast

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.dewijones92.totum.R
import com.dewijones92.totum.cast.AirPlayPairingUiState
import com.dewijones92.totum.cast.NearbyDeviceController

@Composable
fun AirPlayPinDialog(controller: NearbyDeviceController) {
    val state by controller.pairingState.collectAsStateWithLifecycle()
    val current = state ?: return
    var pin by remember(current.device.id, current is AirPlayPairingUiState.AwaitingPin) { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = controller::cancelPairing,
        modifier = Modifier.testTag(AIRPLAY_PIN_DIALOG_TAG),
        title = {
            Text(stringResource(R.string.airplay_pin_title, current.device.name))
        },
        text = {
            AirPlayPinDialogBody(
                state = current,
                pin = pin,
                onPinChange = { next -> pin = next.filter(Char::isDigit) },
                onSubmit = { if (pin.isNotBlank()) controller.submitPin(pin) },
            )
        },
        confirmButton = {
            when (current) {
                is AirPlayPairingUiState.AwaitingPin -> {
                    TextButton(
                        onClick = { controller.submitPin(pin) },
                        enabled = pin.isNotBlank(),
                        modifier = Modifier.testTag(AIRPLAY_PIN_SUBMIT_TAG),
                    ) {
                        Text(stringResource(R.string.airplay_pin_pair))
                    }
                }
                is AirPlayPairingUiState.Failed -> {
                    TextButton(
                        onClick = controller::retryPairing,
                        modifier = Modifier.testTag(AIRPLAY_PIN_RETRY_TAG),
                    ) {
                        Text(stringResource(R.string.airplay_pin_retry))
                    }
                }
                is AirPlayPairingUiState.Starting, is AirPlayPairingUiState.Verifying -> Unit
            }
        },
        dismissButton = {
            TextButton(
                onClick = controller::cancelPairing,
                modifier = Modifier.testTag(AIRPLAY_PIN_CANCEL_TAG),
            ) {
                Text(stringResource(R.string.airplay_pin_cancel))
            }
        },
    )
}

@Composable
private fun AirPlayPinDialogBody(
    state: AirPlayPairingUiState,
    pin: String,
    onPinChange: (String) -> Unit,
    onSubmit: () -> Unit,
) {
    when (state) {
        is AirPlayPairingUiState.Starting -> {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                CircularProgressIndicator(modifier = Modifier.size(SPINNER_SIZE), strokeWidth = 2.dp)
                Text(stringResource(R.string.airplay_pin_starting, state.device.name))
            }
        }
        is AirPlayPairingUiState.AwaitingPin -> {
            OutlinedTextField(
                value = pin,
                onValueChange = onPinChange,
                label = { Text(stringResource(R.string.airplay_pin_label)) },
                singleLine = true,
                keyboardOptions = KeyboardOptions(
                    keyboardType = KeyboardType.Number,
                    imeAction = ImeAction.Done,
                ),
                keyboardActions = KeyboardActions(onDone = { onSubmit() }),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag(AIRPLAY_PIN_INPUT_TAG),
            )
        }
        is AirPlayPairingUiState.Verifying -> {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                CircularProgressIndicator(modifier = Modifier.size(SPINNER_SIZE), strokeWidth = 2.dp)
                Text(stringResource(R.string.airplay_pin_verifying, state.device.name))
            }
        }
        is AirPlayPairingUiState.Failed -> {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    stringResource(R.string.airplay_pin_failed, state.reason),
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.testTag(AIRPLAY_PIN_ERROR_TAG),
                )
            }
        }
    }
}

const val AIRPLAY_PIN_DIALOG_TAG: String = "airplay-pin-dialog"
const val AIRPLAY_PIN_INPUT_TAG: String = "airplay-pin-input"
const val AIRPLAY_PIN_SUBMIT_TAG: String = "airplay-pin-submit"
const val AIRPLAY_PIN_RETRY_TAG: String = "airplay-pin-retry"
const val AIRPLAY_PIN_CANCEL_TAG: String = "airplay-pin-cancel"
const val AIRPLAY_PIN_ERROR_TAG: String = "airplay-pin-error"
private val SPINNER_SIZE = 20.dp
