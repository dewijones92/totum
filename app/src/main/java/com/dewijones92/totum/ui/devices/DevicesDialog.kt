package com.dewijones92.totum.ui.devices

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.dewijones92.totum.R
import com.dewijones92.totum.data.home.SignedInDevice

internal sealed interface DevicesDialog {
    /** What was on the page when it was asked: a device that signs in meanwhile is not signed out with them. */
    data class SignOut(val devices: List<SignedInDevice>) : DevicesDialog

    data object Rename : DevicesDialog
}

@Composable
internal fun DevicesDialogs(
    asking: DevicesDialog?,
    about: MyDevicesViewModel.About,
    nameNow: () -> String,
    onDone: () -> Unit,
    onSignOut: (List<SignedInDevice>) -> Unit,
    onRename: (String) -> Unit,
) {
    when (asking) {
        null -> Unit
        is DevicesDialog.SignOut -> SignOutDialog(asking.devices, about, onDone) {
            onDone()
            onSignOut(asking.devices)
        }
        DevicesDialog.Rename -> RenameDialog(nameNow, onDone) { name ->
            onDone()
            onRename(name)
        }
    }
}

@Composable
private fun SignOutDialog(
    devices: List<SignedInDevice>,
    about: MyDevicesViewModel.About,
    onNo: () -> Unit,
    onYes: () -> Unit,
) {
    val one = devices.singleOrNull()?.let { titleOf(it, about.marks[it.id]) }
    AlertDialog(
        onDismissRequest = onNo,
        title = {
            Text(
                one?.let { stringResource(R.string.devices_confirm_title, it) }
                    ?: pluralStringResource(R.plurals.devices_confirm_all_title, devices.size, devices.size),
            )
        },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), Arrangement.spacedBy(8.dp)) {
                Text(stringResource(R.string.devices_confirm_ends))
                Text(stringResource(R.string.devices_confirm_stays))
                Text(stringResource(R.string.devices_confirm_again))
            }
        },
        confirmButton = {
            TextButton(onClick = onYes, modifier = Modifier.testTag(CONFIRM_TAG)) {
                Text(stringResource(R.string.devices_sign_out))
            }
        },
        dismissButton = { TextButton(onClick = onNo) { Text(stringResource(R.string.cancel)) } },
    )
}

@Composable
private fun RenameDialog(nameNow: () -> String, onNo: () -> Unit, onYes: (String) -> Unit) {
    var name by remember { mutableStateOf(nameNow()) }
    AlertDialog(
        onDismissRequest = onNo,
        title = { Text(stringResource(R.string.devices_rename_title)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), Arrangement.spacedBy(8.dp)) {
                Text(stringResource(R.string.devices_rename_why))
                DeviceNameField(name) { name = it }
            }
        },
        confirmButton = {
            TextButton(onClick = { onYes(name) }) { Text(stringResource(R.string.devices_rename_yes)) }
        },
        dismissButton = { TextButton(onClick = onNo) { Text(stringResource(R.string.cancel)) } },
    )
}

@Composable
internal fun DeviceNameField(name: String, modifier: Modifier = Modifier, onName: (String) -> Unit) {
    OutlinedTextField(
        value = name,
        onValueChange = onName,
        label = { Text(stringResource(R.string.devices_name_label)) },
        singleLine = true,
        modifier = modifier.testTag(NAME_TAG),
    )
}

internal const val CONFIRM_TAG = "devices-confirm"
internal const val NAME_TAG = "devices-name"
