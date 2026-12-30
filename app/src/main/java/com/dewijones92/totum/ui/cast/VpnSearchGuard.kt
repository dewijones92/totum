package com.dewijones92.totum.ui.cast

import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import com.dewijones92.totum.R
import com.dewijones92.totum.cast.VpnSearchWarningGate

internal class VpnSearchGuard(
    private val gate: VpnSearchWarningGate,
    private val vpnActiveProvider: () -> Boolean,
    private val onProceed: () -> Unit,
) {
    var dialogVisible: Boolean by mutableStateOf(false)
        private set

    fun requestOpen() {
        val allowed = gate.requestOpen(vpnActiveProvider())
        dialogVisible = gate.dialogVisible
        if (allowed) onProceed()
    }

    fun continueSearch() {
        gate.continueSearch()
        dialogVisible = gate.dialogVisible
        onProceed()
    }

    fun dismiss() {
        gate.dismiss()
        dialogVisible = gate.dialogVisible
    }

    fun onClosed() {
        gate.searchClosed()
    }
}

@Composable
internal fun rememberVpnSearchGuard(
    surface: String,
    vpnActive: Boolean,
    onProceed: () -> Unit,
): VpnSearchGuard {
    val currentVpn = rememberUpdatedState(vpnActive)
    val currentProceed = rememberUpdatedState(onProceed)
    val guard = remember(surface) {
        VpnSearchGuard(
            gate = VpnSearchWarningGate(surface),
            vpnActiveProvider = { currentVpn.value },
            onProceed = { currentProceed.value() },
        )
    }
    VpnDeviceSearchWarningDialog(
        visible = guard.dialogVisible,
        onContinue = guard::continueSearch,
        onDismiss = guard::dismiss,
    )
    return guard
}

@Composable
internal fun VpnDeviceSearchWarningDialog(
    visible: Boolean,
    onContinue: () -> Unit,
    onDismiss: () -> Unit,
) {
    if (!visible) return
    val context = LocalContext.current
    AlertDialog(
        onDismissRequest = onDismiss,
        modifier = Modifier.testTag(VPN_SEARCH_WARNING_DIALOG_TAG),
        title = { Text(stringResource(R.string.cast_vpn_search_title)) },
        text = {
            Text(
                text = stringResource(R.string.cast_vpn_search_body),
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.testTag(VPN_SEARCH_WARNING_BODY_TAG),
            )
        },
        confirmButton = {
            TextButton(
                onClick = onContinue,
                modifier = Modifier.testTag(VPN_SEARCH_WARNING_CONTINUE_TAG),
            ) {
                Text(stringResource(R.string.cast_vpn_search_continue))
            }
        },
        dismissButton = {
            TextButton(
                onClick = {
                    onDismiss()
                    openVpnSettings(context)
                },
                modifier = Modifier.testTag(VPN_SEARCH_WARNING_SETTINGS_TAG),
            ) {
                Text(stringResource(R.string.cast_vpn_open_settings))
            }
        },
    )
}

const val VPN_SEARCH_WARNING_DIALOG_TAG: String = "vpn-search-warning-dialog"
const val VPN_SEARCH_WARNING_BODY_TAG: String = "vpn-search-warning-body"
const val VPN_SEARCH_WARNING_CONTINUE_TAG: String = "vpn-search-warning-continue"
const val VPN_SEARCH_WARNING_SETTINGS_TAG: String = "vpn-search-warning-settings"
