package com.dewijones92.totum.ui.queue

import androidx.compose.foundation.layout.heightIn
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.dewijones92.totum.R
import com.dewijones92.totum.common.DeviceWord
import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.data.targets.TargetColours
import com.dewijones92.totum.targets.TargetsRepository
import com.dewijones92.totum.ui.cast.LocalNearbyDevices
import com.dewijones92.totum.ui.common.LocalCastingTo
import com.dewijones92.totum.ui.common.LocalExpandPlayer

/** The nearby device this phone's queue plays on, whether it is reached by Google Cast, AirPlay, DLNA or Totum TV. */
@Composable
internal fun castingToNow(): String? {
    val nearby = LocalNearbyDevices.current?.connectedDeviceName?.collectAsStateWithLifecycle()?.value
    return LocalCastingTo.current ?: nearby
}

/**
 * The nearby device in use, beside this phone's own chip. It has no queue of its own, so it says whose it plays, in
 * this phone's colour, and it is a button rather than one more queue to pick.
 */
@Composable
internal fun NearbyChip(device: String, targets: TargetsRepository, colours: Map<String, Long>, selected: String?) {
    val openPlayer = LocalExpandPlayer.current
    TargetChip(
        label = stringResource(R.string.nearby_device_label, device),
        colour = TargetColours.of(colours, TargetColours.PHONE_ID).asColour(),
        selected = false,
        role = Role.Button,
        onClick = {
            Diag.log("targets", "dewidebug nearby chip tapped while ${selected ?: "this phone"}'s queue is shown")
            if (selected == null) openPlayer() else targets.choosePhone()
        },
        modifier = Modifier.heightIn(min = NEARBY_CHIP_HEIGHT).testTag(NEARBY_CHIP_TAG),
        doing = stringResource(R.string.nearby_chip_doing, DeviceWord.thisDevice),
    )
}

/** How many nearby devices are behind the "Play on…" chip, so nobody has to open it to know there are any. */
@Composable
internal fun moreDevicesLabel(nearby: Int): String =
    if (nearby == 0) {
        stringResource(R.string.target_chip_more)
    } else {
        pluralStringResource(R.plurals.target_chip_more_nearby, nearby, nearby)
    }

const val NEARBY_CHIP_TAG = "nearby-chip"
private val NEARBY_CHIP_HEIGHT = 50.dp
