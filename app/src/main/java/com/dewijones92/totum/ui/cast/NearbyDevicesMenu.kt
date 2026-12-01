package com.dewijones92.totum.ui.cast

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.dewijones92.totum.R
import com.dewijones92.totum.cast.NearbyDeviceController
import com.dewijones92.totum.playback.cast.discovery.DiscoveredDevice
import com.dewijones92.totum.playback.cast.discovery.DiscoveredProtocol

val LocalNearbyDevices = staticCompositionLocalOf<NearbyDeviceController?> { null }

@Composable
internal fun nearbyProtocolHint(device: DiscoveredDevice, isPaired: Boolean): String = when (device.protocol) {
    DiscoveredProtocol.CHROMECAST -> stringResource(R.string.nearby_protocol_chromecast)
    DiscoveredProtocol.DLNA -> stringResource(R.string.nearby_protocol_dlna)
    DiscoveredProtocol.AIRPLAY -> if (!device.requiresPairing || isPaired) {
        stringResource(R.string.nearby_protocol_airplay)
    } else {
        stringResource(R.string.nearby_protocol_airplay_pair)
    }
}

@Composable
internal fun NearbyDropdownItems(
    devices: List<DiscoveredDevice>,
    connectedName: String?,
    isPaired: (DiscoveredDevice) -> Boolean,
    showDivider: Boolean,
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
