package com.dewijones92.totum.ui.cast

import android.content.Context
import android.content.Intent
import android.provider.Settings
import androidx.annotation.StringRes
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.dewijones92.totum.R
import com.dewijones92.totum.cast.NearbyDeviceController
import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.playback.cast.discovery.DiscoveredDevice
import com.dewijones92.totum.playback.cast.discovery.DiscoveredProtocol
import com.dewijones92.totum.tell.teller

internal fun openVpnSettings(context: Context) {
    runCatching {
        context.startActivity(Intent(Settings.ACTION_VPN_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }.onFailure {
        Diag.warn("nearby-cast", "dewidebug the VPN settings could not be opened", it)
        context.teller.failed(context.getString(R.string.cast_vpn_settings_failed), "nearby-cast")
    }
}

val LocalNearbyDevices = staticCompositionLocalOf<NearbyDeviceController?> { null }

@Composable
internal fun CastVpnWarningCard(device: String?, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val body = if (device != null) {
        stringResource(R.string.cast_strip_vpn, device)
    } else {
        stringResource(R.string.cast_vpn_banner_nearby_body)
    }
    Surface(
        color = MaterialTheme.colorScheme.errorContainer,
        contentColor = MaterialTheme.colorScheme.onErrorContainer,
        shape = RoundedCornerShape(10.dp),
        modifier = modifier.fillMaxWidth().testTag(CAST_VPN_BANNER_TAG),
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Text(
                text = stringResource(R.string.cast_vpn_banner_title),
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
            )
            Text(text = body, style = MaterialTheme.typography.bodySmall)
            FilledTonalButton(
                onClick = { openVpnSettings(context) },
                colors = ButtonDefaults.filledTonalButtonColors(
                    containerColor = MaterialTheme.colorScheme.error,
                    contentColor = MaterialTheme.colorScheme.onError,
                ),
                modifier = Modifier.testTag(CAST_VPN_SETTINGS_TAG),
            ) {
                Text(stringResource(R.string.cast_vpn_open_settings))
            }
        }
    }
}

@Composable
internal fun nearbySingleProtocolHint(device: DiscoveredDevice, isPaired: Boolean): String =
    when (device.protocol) {
        DiscoveredProtocol.TOTUM_TV -> stringResource(
            when {
                !isPaired -> R.string.nearby_protocol_totum_tv_pair
                device.remembered -> R.string.nearby_protocol_totum_tv_not_found
                else -> R.string.nearby_protocol_totum_tv
            },
        )
        DiscoveredProtocol.CHROMECAST -> stringResource(R.string.nearby_protocol_chromecast)
        DiscoveredProtocol.DLNA -> stringResource(R.string.nearby_protocol_dlna)
        DiscoveredProtocol.AIRPLAY -> if (!device.requiresPairing || isPaired) {
            stringResource(R.string.nearby_protocol_airplay)
        } else {
            stringResource(R.string.nearby_protocol_airplay_pair)
        }
    }

@Composable
internal fun nearbyProtocolHint(device: DiscoveredDevice, isPaired: Boolean): String {
    if (device.alternatives.isEmpty()) return nearbySingleProtocolHint(device, isPaired)
    val labels = device.allOptions.map { option ->
        when (option.protocol) {
            DiscoveredProtocol.TOTUM_TV -> stringResource(R.string.nearby_protocol_totum_tv)
            DiscoveredProtocol.CHROMECAST -> stringResource(R.string.nearby_protocol_chromecast)
            DiscoveredProtocol.DLNA -> stringResource(R.string.nearby_protocol_dlna)
            DiscoveredProtocol.AIRPLAY -> stringResource(R.string.nearby_protocol_airplay)
        }
    }
    return labels.joinToString(" · ")
}

@StringRes
internal fun nearbyProtocolReasonRes(protocol: DiscoveredProtocol): Int = when (protocol) {
    DiscoveredProtocol.TOTUM_TV -> R.string.nearby_protocol_reason_totum_tv
    DiscoveredProtocol.CHROMECAST -> R.string.nearby_protocol_reason_chromecast
    DiscoveredProtocol.AIRPLAY -> R.string.nearby_protocol_reason_airplay
    DiscoveredProtocol.DLNA -> R.string.nearby_protocol_reason_dlna
}

@Composable
fun NearbyProtocolChooserDialog(controller: NearbyDeviceController) {
    val choice by controller.protocolChoiceState.collectAsStateWithLifecycle()
    val current = choice ?: return
    AlertDialog(
        onDismissRequest = controller::dismissProtocolChoice,
        modifier = Modifier.testTag(NEARBY_CHOOSER_DIALOG_TAG),
        title = { Text(stringResource(R.string.nearby_chooser_title, current.device.name)) },
        text = {
            Column(
                verticalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.verticalScroll(rememberScrollState()),
            ) {
                Text(
                    text = stringResource(R.string.nearby_chooser_body),
                    style = MaterialTheme.typography.bodyMedium,
                )
                current.options.forEachIndexed { index, option ->
                    val label = nearbySingleProtocolHint(option, controller.isPaired(option))
                    val reason = stringResource(nearbyProtocolReasonRes(option.protocol))
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        tonalElevation = if (index == 0) 3.dp else 1.dp,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag(NEARBY_CHOOSER_OPTION_PREFIX + option.protocol.name.lowercase())
                            .clickable { controller.chooseProtocol(option) },
                    ) {
                        Column(
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Text(
                                text = label,
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = if (index == 0) FontWeight.Bold else FontWeight.Medium,
                            )
                            Text(
                                text = if (index == 0) {
                                    stringResource(R.string.nearby_chooser_recommended, reason)
                                } else {
                                    reason
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = if (index == 0) {
                                    MaterialTheme.colorScheme.primary
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                },
                                modifier = Modifier.testTag(
                                    NEARBY_CHOOSER_REASON_PREFIX + option.protocol.name.lowercase(),
                                ),
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = {
            TextButton(
                onClick = controller::dismissProtocolChoice,
                modifier = Modifier.testTag(NEARBY_CHOOSER_CANCEL_TAG),
            ) {
                Text(stringResource(R.string.nearby_chooser_cancel))
            }
        },
    )
}

@Suppress("LongParameterList")
@Composable
internal fun NearbyDropdownItems(
    devices: List<DiscoveredDevice>,
    connectedName: String?,
    isPaired: (DiscoveredDevice) -> Boolean,
    showDivider: Boolean,
    vpnBlocking: Boolean = false,
    onPick: (DiscoveredDevice) -> Unit,
) {
    if (devices.isEmpty()) return
    if (showDivider) HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))
    Text(
        stringResource(R.string.play_on_nearby_header),
        style = MaterialTheme.typography.labelMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier
            .padding(horizontal = 16.dp, vertical = 6.dp)
            .testTag(NEARBY_HEADER_TAG),
    )
    if (vpnBlocking) {
        CastVpnWarningCard(
            device = null,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp),
        )
    }
    devices.forEach { device ->
        val tick = if (device.name == connectedName) " ✅" else ""
        val hint = nearbyProtocolHint(device, isPaired(device))
        DropdownMenuItem(
            text = {
                Column {
                    Text(stringResource(R.string.nearby_device_label, device.name) + tick)
                    Text(
                        hint,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            },
            onClick = { onPick(device) },
            modifier = Modifier.testTag(NEARBY_OPTION_PREFIX + device.id),
        )
    }
}

@Composable
internal fun NearbySheetItems(
    devices: List<DiscoveredDevice>,
    isPaired: (DiscoveredDevice) -> Boolean,
    showDivider: Boolean,
    vpnBlocking: Boolean = false,
    onPick: (DiscoveredDevice) -> Unit,
) {
    if (devices.isEmpty()) return
    if (showDivider) {
        HorizontalDivider(
            modifier = Modifier.padding(start = 56.dp, end = 24.dp, top = 4.dp, bottom = 4.dp),
        )
    }
    Text(
        stringResource(R.string.play_on_nearby_header),
        style = MaterialTheme.typography.labelMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier
            .padding(start = 72.dp, end = 24.dp, top = 6.dp, bottom = 4.dp)
            .testTag(NEARBY_HEADER_TAG),
    )
    if (vpnBlocking) {
        CastVpnWarningCard(
            device = null,
            modifier = Modifier.padding(start = 56.dp, end = 24.dp, top = 4.dp, bottom = 6.dp),
        )
    }
    devices.forEach { device ->
        val hint = nearbyProtocolHint(device, isPaired(device))
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .testTag(NEARBY_OPTION_PREFIX + device.id)
                .fillMaxWidth()
                .clickable { onPick(device) }
                .padding(start = 72.dp, end = 24.dp, top = 12.dp, bottom = 12.dp),
        ) {
            Column {
                Text(
                    stringResource(R.string.nearby_device_label, device.name),
                    style = MaterialTheme.typography.bodyLarge,
                )
                Text(
                    hint,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

const val NEARBY_HEADER_TAG: String = "play-on-nearby-header"
const val NEARBY_OPTION_PREFIX: String = "play-on-nearby-"
const val CAST_VPN_BANNER_TAG: String = "cast-vpn-banner"
const val CAST_VPN_SETTINGS_TAG: String = "cast-vpn-settings"
const val NEARBY_CHOOSER_DIALOG_TAG: String = "nearby-protocol-chooser"
const val NEARBY_CHOOSER_OPTION_PREFIX: String = "nearby-protocol-option-"
const val NEARBY_CHOOSER_REASON_PREFIX: String = "nearby-protocol-reason-"
const val NEARBY_CHOOSER_CANCEL_TAG: String = "nearby-protocol-cancel"
