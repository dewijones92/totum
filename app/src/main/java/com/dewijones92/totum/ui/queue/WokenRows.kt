package com.dewijones92.totum.ui.queue

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.dewijones92.totum.R
import com.dewijones92.totum.targets.TargetsRepository
import com.dewijones92.totum.targets.wake.Woken

/** The devices this phone woke that can be taken back now, whichever device is chosen (ADR 359). */
@Composable
internal fun wokenToOffer(targets: TargetsRepository): List<Woken> {
    val woken by targets.wakes.wayBack.woken.collectAsStateWithLifecycle()
    val chosen by targets.selected.collectAsStateWithLifecycle()
    return woken.filter { it.offersTheWayBack(chosen) }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun WokenRows(targets: TargetsRepository, offered: List<Woken>, padStatusBar: Boolean) {
    if (offered.isEmpty()) return
    Surface(
        color = MaterialTheme.colorScheme.tertiaryContainer,
        contentColor = MaterialTheme.colorScheme.onTertiaryContainer,
        modifier = Modifier.fillMaxWidth().testTag(WOKEN_ROWS_TAG),
    ) {
        Column(
            Modifier
                .then(if (padStatusBar) Modifier.windowInsetsPadding(WindowInsets.statusBars) else Modifier)
                .padding(horizontal = 16.dp, vertical = 6.dp),
        ) {
            offered.forEach { device ->
                Text(
                    stringResource(if (device.awake) R.string.woken_awake else R.string.woken_coming_on, device.label),
                    style = MaterialTheme.typography.titleSmall,
                )
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilledTonalButton(
                        onClick = { targets.switchOff(device.id) },
                        modifier = Modifier.testTag(WOKEN_OFF_PREFIX + device.id),
                    ) { Text(stringResource(R.string.woken_switch_off)) }
                    TextButton(
                        onClick = { targets.wakes.wayBack.putAway(device.id) },
                        modifier = Modifier.testTag(WOKEN_LEAVE_PREFIX + device.id),
                        colors = ButtonDefaults.textButtonColors(contentColor = LocalContentColor.current),
                    ) { Text(stringResource(R.string.woken_leave_on)) }
                }
            }
        }
    }
}

const val WOKEN_ROWS_TAG = "woken-rows"
const val WOKEN_OFF_PREFIX = "woken-off-"
const val WOKEN_LEAVE_PREFIX = "woken-leave-"
