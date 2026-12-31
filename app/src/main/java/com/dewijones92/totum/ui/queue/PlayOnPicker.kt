package com.dewijones92.totum.ui.queue

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import com.dewijones92.totum.R
import com.dewijones92.totum.cast.NearbyDeviceController
import com.dewijones92.totum.data.targets.PlayOn
import com.dewijones92.totum.data.targets.PlayOnHint
import com.dewijones92.totum.data.targets.PlayOnOption
import com.dewijones92.totum.data.targets.TargetColours
import com.dewijones92.totum.data.targets.TargetState
import com.dewijones92.totum.data.targets.connection
import com.dewijones92.totum.playback.cast.discovery.DiscoveredDevice
import com.dewijones92.totum.targets.TargetsRepository
import com.dewijones92.totum.ui.cast.LocalNearbyDevices
import com.dewijones92.totum.ui.cast.NearbyDropdownItems
import com.dewijones92.totum.ui.cast.NearbyPick
import com.dewijones92.totum.ui.cast.eachDeviceOnce
import com.dewijones92.totum.ui.cast.rememberVpnSearchGuard

private data class PlayOnRowState(
    val targets: TargetsRepository,
    val options: List<PlayOnOption>,
    val listed: List<TargetState>,
    val colours: Map<String, Long>,
    val selected: String?,
    val address: String?,
    val unreachable: Boolean,
    val nearby: NearbyDeviceController?,
    val nearbyDevices: List<DiscoveredDevice>,
    val nearbyConnected: String?,
    val nearbyProblem: String?,
    val castingTo: String?,
)

@Composable
fun PlayOnRow(targets: TargetsRepository, padStatusBar: Boolean, modifier: Modifier = Modifier) {
    val nearby = LocalNearbyDevices.current
    val nearbyDevices = nearby?.devices?.collectAsStateWithLifecycle()?.value.orEmpty()
    val nearbyConnected = nearby?.connectedDeviceName?.collectAsStateWithLifecycle()?.value
    val nearbyProblem = nearby?.problem?.collectAsStateWithLifecycle()?.value
    val castingTo = castingToNow()
    val hasNearby = nearbyDevices.isNotEmpty() || castingTo != null
    if (!targets.available && !hasNearby) return
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val selected by targets.selected.collectAsStateWithLifecycle()
    val driving = selected != null
    LaunchedEffect(targets, lifecycle, driving) {
        if (!targets.available) return@LaunchedEffect
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            targets.watchWhile(if (driving) DRIVING_WATCH_MS else IDLE_WATCH_MS)
        }
    }
    val options by targets.options.collectAsStateWithLifecycle()
    val address by targets.browserAddress.collectAsStateWithLifecycle()
    val unreachable by targets.homeUnreachable.collectAsStateWithLifecycle()
    val hasHomeOptions = targets.available && (options.size > 1 || address != null || unreachable)
    if (!hasHomeOptions && !hasNearby) return
    val listed by targets.targets.collectAsStateWithLifecycle()
    val colours by targets.colours.collectAsStateWithLifecycle()
    val state = PlayOnRowState(
        targets = targets,
        options = options,
        listed = listed,
        colours = colours,
        selected = selected,
        address = address,
        unreachable = unreachable,
        nearby = nearby,
        nearbyDevices = nearbyDevices,
        nearbyConnected = nearbyConnected,
        nearbyProblem = nearbyProblem,
        castingTo = castingTo,
    )
    PlayOnRowContent(state = state, padStatusBar = padStatusBar, modifier = modifier)
}

@Composable
private fun PlayOnRowContent(state: PlayOnRowState, padStatusBar: Boolean, modifier: Modifier) {
    val hasNearby = state.nearbyDevices.isNotEmpty() || state.castingTo != null
    var adding by remember { mutableStateOf(false) }
    Column(
        modifier = modifier
            .then(if (padStatusBar) Modifier.windowInsetsPadding(WindowInsets.statusBars) else Modifier)
            .padding(horizontal = 12.dp, vertical = 2.dp)
            .testTag(PLAY_ON_ROW_TAG),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(stringResource(R.string.play_on_label), style = MaterialTheme.typography.labelLarge)
            if (state.unreachable && !hasNearby) {
                Text(
                    stringResource(R.string.play_on_home_unreachable),
                    style = MaterialTheme.typography.labelLarge,
                    modifier = Modifier.testTag(PLAY_ON_UNREACHABLE_TAG),
                )
            }
            if (!state.unreachable || state.options.size > 1 || hasNearby) {
                PlayOnChipDropdown(state = state, onAddBrowser = { adding = true })
            }
        }
        if (state.unreachable && hasNearby) {
            Text(
                stringResource(R.string.play_on_home_unreachable),
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.testTag(PLAY_ON_UNREACHABLE_TAG),
            )
        }
        state.nearbyProblem?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
    }
    state.address?.takeIf { adding }?.let { AddBrowserDialog(it) { adding = false } }
}

@Composable
private fun PlayOnChipDropdown(state: PlayOnRowState, onAddBrowser: () -> Unit) {
    val current = PlayOn.resolve(state.selected, state.options)
    val chipLabel = if (state.selected == null && state.castingTo != null) {
        stringResource(R.string.nearby_device_label, state.castingTo)
    } else {
        current.target.chipLabel(current.power)
    }
    val doing = doingLines(state.listed)
    val chipStates = stateLines(state.listed)
    var open by remember { mutableStateOf(false) }
    val once = eachDeviceOnce(state.nearby, state.options, state.nearbyDevices)
    val currentId = current.id.takeIf { state.castingTo == null || state.selected != null }
    val vpnActive = state.nearby?.vpnActive?.collectAsStateWithLifecycle()?.value == true
    val searchGuard = rememberVpnSearchGuard("play-on-row", vpnActive) { open = true }
    val close = {
        open = false
        searchGuard.onClosed()
    }
    Box {
        TargetChip(
            label = stringResource(R.string.play_on_current, chipLabel),
            colour = TargetColours.of(state.colours, current.id).asColour(),
            selected = true,
            role = Role.DropdownList,
            onClick = { searchGuard.requestOpen() },
            connection = state.listed.firstOrNull { it.target.id == current.id }?.connection,
            doing = chipStates[current.id],
        )
        DropdownMenu(
            expanded = open,
            onDismissRequest = close,
        ) {
            PlayOnMenuItems(
                options = once.fromHome,
                colours = state.colours,
                currentId = currentId,
                doing = doing,
                onSwitchOff = {
                    open = false
                    searchGuard.onClosed()
                    state.targets.switchOffFromAList(it)
                },
            ) { option ->
                close()
                if (option.isPhone && state.nearbyConnected != null) state.nearby?.disconnect()
                state.targets.choose(option)
            }
            state.address?.let {
                AddBrowserEntry({
                    close()
                    onAddBrowser()
                })
            }
            val vpnBlocking = state.nearby?.vpnBlockingLan?.collectAsStateWithLifecycle()?.value == true
            NearbyDropdownItems(
                rows = once.nearby,
                connectedName = state.nearbyConnected,
                showDivider = true,
                pick = NearbyPick(
                    nearby = state.nearby,
                    chosenAtHome = currentId,
                    onHome = {
                        close()
                        state.targets.choose(it)
                    },
                    onPhone = {
                        close()
                        state.nearby?.connect(it)
                    },
                    onLetIn = close,
                ),
                vpnBlocking = vpnBlocking,
            )
        }
    }
}

@Composable
internal fun PlayOnMenuItems(
    options: List<PlayOnOption>,
    colours: Map<String, Long>,
    currentId: String?,
    doing: Map<String, String> = emptyMap(),
    onSwitchOff: (String) -> Unit,
    onPick: (PlayOnOption) -> Unit,
) {
    options.forEach { option ->
        DropdownMenuItem(
            leadingIcon = {
                Box(
                    Modifier
                        .size(DOT)
                        .testTag(PLAY_ON_DOT_PREFIX + option.id)
                        .background(TargetColours.of(colours, option.id).asColour(), CircleShape),
                )
            },
            text = {
                Column {
                    val tick = if (option.id == currentId) " ✅" else ""
                    Text(option.target.chipLabel(option.power) + tick)
                    doing[option.id]?.let {
                        Text(
                            it,
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.testTag(PLAY_ON_DOING_PREFIX + option.id),
                        )
                    }
                    PlayOnHintLine(option)
                }
            },
            onClick = { onPick(option) },
            modifier = Modifier.testTag(PLAY_ON_OPTION_PREFIX + option.id),
        )
        if (option.offersSwitchOff) {
            DropdownMenuItem(
                text = {
                    Text(
                        stringResource(R.string.device_switch_off, option.target.label),
                        Modifier.padding(start = SWITCH_OFF_INDENT),
                    )
                },
                onClick = { onSwitchOff(option.id) },
                modifier = Modifier.testTag(SWITCH_OFF_PREFIX + option.id),
            )
        }
    }
}

@Composable
internal fun AddBrowserEntry(onClick: () -> Unit, modifier: Modifier = Modifier) {
    Text(
        stringResource(R.string.play_on_add_browser),
        modifier = modifier
            .fillMaxWidth()
            .testTag(ADD_BROWSER_TAG)
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 12.dp),
    )
}

@Composable
internal fun AddBrowserDialog(address: String, onDismiss: () -> Unit) {
    val clipboard = LocalClipboardManager.current
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.play_on_add_browser)) },
        text = {
            Text(
                stringResource(R.string.play_on_add_browser_how, address),
                modifier = Modifier.testTag(ADD_BROWSER_HOW_TAG),
            )
        },
        confirmButton = {
            TextButton(onClick = { clipboard.setText(AnnotatedString(address)) }) {
                Text(stringResource(R.string.play_on_copy_address))
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.play_on_add_browser_done)) } },
    )
}

@Composable
internal fun PlayOnHintLine(option: PlayOnOption) {
    val hint = when (option.hint) {
        PlayOnHint.NONE -> return
        PlayOnHint.WAKES_WHEN_PICKED -> R.string.play_on_asleep_hint
        PlayOnHint.STARTS_WHEN_PICKED -> R.string.play_on_starts_app_hint
        PlayOnHint.SWITCH_ON_BY_HAND -> R.string.play_on_by_hand_hint
        PlayOnHint.JELLYFIN_ONLY -> R.string.play_on_jellyfin_only_hint
        PlayOnHint.JELLYFIN_NOT_OPEN -> R.string.play_on_jellyfin_not_open_hint
    }
    Text(stringResource(hint), style = MaterialTheme.typography.bodySmall)
}

const val PLAY_ON_UNREACHABLE_TAG = "play-on-unreachable"
const val ADD_BROWSER_TAG = "play-on-add-browser"
const val ADD_BROWSER_HOW_TAG = "play-on-add-browser-how"
const val PLAY_ON_ROW_TAG = "play-on-row"
const val PLAY_ON_OPTION_PREFIX = "play-on-option-"
const val PLAY_ON_DOT_PREFIX = "play-on-dot-"
const val PLAY_ON_DOING_PREFIX = "play-on-doing-"
const val SWITCH_OFF_PREFIX = "switch-off-"
private const val IDLE_WATCH_MS = 10_000L
private const val DRIVING_WATCH_MS = 3_000L
private val DOT = 12.dp
private val SWITCH_OFF_INDENT = 36.dp
