package com.dewijones92.totum.ui.cast

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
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
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.dewijones92.totum.R
import com.dewijones92.totum.cast.NearbyDeviceController
import com.dewijones92.totum.cast.NearbyPairingUiState
import com.dewijones92.totum.playback.cast.discovery.DiscoveredProtocol
import com.dewijones92.totum.playback.cast.tv.StayChoice

@Composable
fun NearbyPinDialog(controller: NearbyDeviceController) {
    val state by controller.pairingState.collectAsStateWithLifecycle()
    val current = state ?: return
    if (current is NearbyPairingUiState.WhoseTv) return WhoseTvDialog(current.device, controller::answerWhoseTv)
    val asksWhoseTv = current.device.protocol == DiscoveredProtocol.TOTUM_TV
    var pin by remember(current.device.id, current is NearbyPairingUiState.AwaitingPin) { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = controller::cancelPairing,
        modifier = Modifier.testTag(NEARBY_PIN_DIALOG_TAG),
        title = {
            Text(stringResource(R.string.nearby_pin_title, current.device.name))
        },
        text = {
            NearbyPinDialogBody(
                state = current,
                pin = pin,
                onPinChange = { next -> pin = next.filter(Char::isDigit) },
                onSubmit = { if (pin.isNotBlank()) controller.submitPin(pin) },
                onWhoseTv = { choice: StayChoice -> controller.submitPin(pin, choice) }.takeIf { asksWhoseTv },
            )
        },
        confirmButton = {
            when (current) {
                is NearbyPairingUiState.AwaitingPin -> if (!asksWhoseTv) {
                    TextButton(
                        onClick = { controller.submitPin(pin) },
                        enabled = pin.isNotBlank(),
                        modifier = Modifier.testTag(NEARBY_PIN_SUBMIT_TAG),
                    ) {
                        Text(stringResource(R.string.nearby_pin_pair))
                    }
                }
                is NearbyPairingUiState.Failed -> {
                    TextButton(
                        onClick = controller::retryPairing,
                        modifier = Modifier.testTag(NEARBY_PIN_RETRY_TAG),
                    ) {
                        Text(stringResource(R.string.nearby_pin_retry))
                    }
                }
                is NearbyPairingUiState.Starting, is NearbyPairingUiState.Verifying,
                is NearbyPairingUiState.WhoseTv,
                -> Unit
            }
        },
        dismissButton = {
            TextButton(
                onClick = controller::cancelPairing,
                modifier = Modifier.testTag(NEARBY_PIN_CANCEL_TAG),
            ) {
                Text(stringResource(R.string.nearby_pin_cancel))
            }
        },
    )
}

@Composable
private fun NearbyPinDialogBody(
    state: NearbyPairingUiState,
    pin: String,
    onPinChange: (String) -> Unit,
    onSubmit: () -> Unit,
    onWhoseTv: ((StayChoice) -> Unit)?,
) {
    val keyboard = LocalSoftwareKeyboardController.current
    when (state) {
        is NearbyPairingUiState.Starting -> {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                CircularProgressIndicator(modifier = Modifier.size(SPINNER_SIZE), strokeWidth = 2.dp)
                Text(stringResource(R.string.nearby_pin_starting, state.device.name))
            }
        }
        is NearbyPairingUiState.AwaitingPin -> Column(
            modifier = Modifier.verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            OutlinedTextField(
                value = pin,
                onValueChange = onPinChange,
                label = { Text(stringResource(R.string.nearby_pin_label)) },
                singleLine = true,
                keyboardOptions = KeyboardOptions(
                    keyboardType = KeyboardType.Number,
                    imeAction = ImeAction.Done,
                ),
                keyboardActions = KeyboardActions(
                    onDone = { if (onWhoseTv == null) onSubmit() else keyboard?.hide() },
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag(NEARBY_PIN_INPUT_TAG),
            )
            if (onWhoseTv != null) {
                Text(stringResource(R.string.whose_tv_question), style = MaterialTheme.typography.titleSmall)
                WhoseTvAnswers(enabled = pin.isNotBlank(), onAnswer = onWhoseTv)
            }
        }
        is NearbyPairingUiState.WhoseTv -> Unit
        is NearbyPairingUiState.Verifying -> {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                CircularProgressIndicator(modifier = Modifier.size(SPINNER_SIZE), strokeWidth = 2.dp)
                Text(stringResource(R.string.nearby_pin_verifying, state.device.name))
            }
        }
        is NearbyPairingUiState.Failed -> {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    stringResource(R.string.nearby_pin_failed, state.reason),
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.testTag(NEARBY_PIN_ERROR_TAG),
                )
            }
        }
    }
}

const val NEARBY_PIN_DIALOG_TAG: String = "nearby-pin-dialog"
const val NEARBY_PIN_INPUT_TAG: String = "nearby-pin-input"
const val NEARBY_PIN_SUBMIT_TAG: String = "nearby-pin-submit"
const val NEARBY_PIN_RETRY_TAG: String = "nearby-pin-retry"
const val NEARBY_PIN_CANCEL_TAG: String = "nearby-pin-cancel"
const val NEARBY_PIN_ERROR_TAG: String = "nearby-pin-error"
private val SPINNER_SIZE = 20.dp
