package com.dewijones92.totum.ui.common

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Cast
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.dewijones92.totum.R
import com.dewijones92.totum.cast.NearbyDeviceController
import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.data.targets.PlayOnOption
import com.dewijones92.totum.data.targets.TargetColours
import com.dewijones92.totum.domain.MediaItem
import com.dewijones92.totum.domain.opensExternally
import com.dewijones92.totum.domain.toPlayableOrNull
import com.dewijones92.totum.playback.cast.discovery.DiscoveredDevice
import com.dewijones92.totum.ui.cast.LocalNearbyDevices
import com.dewijones92.totum.ui.cast.NearbySheetItems
import com.dewijones92.totum.ui.cast.rememberVpnSearchGuard
import com.dewijones92.totum.ui.queue.AddBrowserDialog
import com.dewijones92.totum.ui.queue.AddBrowserEntry
import com.dewijones92.totum.ui.queue.PLAY_ON_DOT_PREFIX
import com.dewijones92.totum.ui.queue.PLAY_ON_OPTION_PREFIX
import com.dewijones92.totum.ui.queue.PLAY_ON_UNREACHABLE_TAG
import com.dewijones92.totum.ui.queue.PlayOnHintLine
import com.dewijones92.totum.ui.queue.SWITCH_OFF_PREFIX
import com.dewijones92.totum.ui.queue.asColour
import com.dewijones92.totum.ui.queue.chipLabel

internal enum class PlayOnSheetEmptyReason {
    HOME_UNREACHABLE,
    VPN_BLOCKING,
    NO_TVS_FOUND,
}

internal fun playOnSheetEmptyReason(
    canUseHome: Boolean,
    homeUnreachable: Boolean,
    vpnBlockingLan: Boolean,
): PlayOnSheetEmptyReason = when {
    canUseHome && homeUnreachable -> PlayOnSheetEmptyReason.HOME_UNREACHABLE
    vpnBlockingLan -> PlayOnSheetEmptyReason.VPN_BLOCKING
    else -> PlayOnSheetEmptyReason.NO_TVS_FOUND
}

@Composable
internal fun PlayOnSheetAction(item: MediaItem?, onDismiss: () -> Unit) {
    if (item == null) return
    val canUseHome = item.canPlayOnADevice()
    val canUseNearby = item.canPlayNearby()
    if (!canUseHome && !canUseNearby) return
    val actions = LocalItemActions.current
    val devices = actions?.devices
    val nearby = LocalNearbyDevices.current
    if (devices == null && nearby == null) return
    val nearbyDevices = nearby?.devices?.collectAsStateWithLifecycle()?.value.orEmpty()
    val options = devices?.options?.collectAsStateWithLifecycle()?.value.orEmpty()
    val colours = devices?.colours?.collectAsStateWithLifecycle()?.value.orEmpty()
    val address = devices?.browserAddress?.collectAsStateWithLifecycle()?.value
    val unreachable = devices?.homeUnreachable?.collectAsStateWithLifecycle()?.value == true
    val hasHomeOptions = canUseHome && (options.size > 1 || address != null)
    val hasNearbyOptions = canUseNearby && nearbyDevices.isNotEmpty()
    if (!hasHomeOptions && !hasNearbyOptions) {
        val vpnBlocking = nearby?.vpnBlockingLan?.collectAsStateWithLifecycle()?.value == true
        PlayOnEmptySheetRow(
            itemId = item.id.value,
            reason = playOnSheetEmptyReason(canUseHome, unreachable, vpnBlocking),
            homeOptionCount = options.size,
            nearbyCount = nearbyDevices.size,
            unreachable = unreachable,
            vpnBlocking = vpnBlocking,
        )
        return
    }
    val homeOptions = options.takeIf { hasHomeOptions && actions != null }.orEmpty()
    val shownNearby = nearbyDevices.takeIf { hasNearbyOptions }.orEmpty()
    val vpnActive = nearby?.vpnActive?.collectAsStateWithLifecycle()?.value == true
    PlayOnSheetExpandable(
        item = item,
        homeOptions = homeOptions,
        colours = colours,
        address = address.takeIf { hasHomeOptions },
        nearby = nearby.takeIf { hasNearbyOptions },
        nearbyDevices = shownNearby,
        vpnActive = vpnActive,
        onPickHome = { option ->
            onDismiss()
            actions?.playOn(item, option)
        },
        onSwitchOff = { id ->
            onDismiss()
            devices?.switchOffFromAList(id)
        },
        onDismiss = onDismiss,
    )
}

@Suppress("LongParameterList")
@Composable
private fun PlayOnSheetExpandable(
    item: MediaItem,
    homeOptions: List<PlayOnOption>,
    colours: Map<String, Long>,
    address: String?,
    nearby: NearbyDeviceController?,
    nearbyDevices: List<DiscoveredDevice>,
    vpnActive: Boolean,
    onPickHome: (PlayOnOption) -> Unit,
    onSwitchOff: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    var open by remember(item.id) { mutableStateOf(false) }
    var adding by remember(item.id) { mutableStateOf(false) }
    val searchGuard = rememberVpnSearchGuard("play-on-sheet", vpnActive) { open = true }
    SheetRow(Icons.Outlined.Cast, stringResource(R.string.play_on_item), PLAY_ON_SHEET_TAG) {
        if (open) {
            open = false
            searchGuard.onClosed()
        } else {
            searchGuard.requestOpen()
        }
    }
    if (open) {
        Column {
            homeOptions.forEach { option ->
                PlayOnHomeSheetOption(option, colours) { onPickHome(option) }
                if (option.offersSwitchOff) SwitchOffSheetOption(option) { onSwitchOff(option.id) }
            }
            address?.let { AddBrowserEntry({ adding = true }, Modifier.padding(start = 56.dp)) }
            if (nearby != null && nearbyDevices.isNotEmpty()) {
                val vpnBlocking = nearby.vpnBlockingLan.collectAsStateWithLifecycle().value
                NearbySheetItems(
                    devices = nearbyDevices,
                    isPaired = nearby::isPaired,
                    showDivider = homeOptions.isNotEmpty() || address != null,
                    vpnBlocking = vpnBlocking,
                ) { device ->
                    onDismiss()
                    nearby.playItemOnNearby(item, device)
                }
            }
        }
    }
    address?.takeIf { adding }?.let { AddBrowserDialog(it) { adding = false } }
}

@Composable
private fun SwitchOffSheetOption(option: PlayOnOption, onClick: () -> Unit) {
    Text(
        stringResource(R.string.device_switch_off, option.target.label),
        style = MaterialTheme.typography.bodyLarge,
        modifier = Modifier
            .testTag(SWITCH_OFF_PREFIX + option.id)
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(start = 96.dp, end = 24.dp, top = 12.dp, bottom = 12.dp),
    )
}

@Composable
private fun PlayOnHomeSheetOption(
    option: PlayOnOption,
    colours: Map<String, Long>,
    onClick: () -> Unit,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .testTag(PLAY_ON_OPTION_PREFIX + option.id)
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(start = 72.dp, end = 24.dp, top = 12.dp, bottom = 12.dp),
    ) {
        Box(
            Modifier
                .padding(end = 12.dp)
                .size(12.dp)
                .testTag(PLAY_ON_DOT_PREFIX + option.id)
                .background(TargetColours.of(colours, option.id).asColour(), CircleShape),
        )
        Column {
            Text(option.target.chipLabel(option.power), style = MaterialTheme.typography.bodyLarge)
            PlayOnHintLine(option)
        }
    }
}

@Composable
private fun PlayOnEmptySheetRow(
    itemId: String,
    reason: PlayOnSheetEmptyReason,
    homeOptionCount: Int,
    nearbyCount: Int,
    unreachable: Boolean,
    vpnBlocking: Boolean,
) {
    LaunchedEffect(itemId, reason) {
        Diag.log(
            "nearby-cast",
            "dewidebug play-on sheet empty for $itemId: reason=$reason homeOptions=$homeOptionCount " +
                "nearby=$nearbyCount homeUnreachable=$unreachable vpnBlockingLan=$vpnBlocking",
        )
    }
    val (labelRes, tag) = when (reason) {
        PlayOnSheetEmptyReason.HOME_UNREACHABLE -> R.string.play_on_home_unreachable to PLAY_ON_UNREACHABLE_TAG
        PlayOnSheetEmptyReason.VPN_BLOCKING -> R.string.play_on_no_tvs_vpn to PLAY_ON_EMPTY_TAG
        PlayOnSheetEmptyReason.NO_TVS_FOUND -> R.string.play_on_no_tvs_found to PLAY_ON_EMPTY_TAG
    }
    SheetRow(Icons.Outlined.Cast, stringResource(labelRes), tag) {}
}

const val PLAY_ON_SHEET_TAG = "play-on-sheet"
const val PLAY_ON_EMPTY_TAG = "play-on-empty"

private fun MediaItem.canPlayOnADevice(): Boolean =
    toPlayableOrNull() != null && !opensExternally

private fun MediaItem.canPlayNearby(): Boolean =
    toPlayableOrNull() != null && !opensExternally
