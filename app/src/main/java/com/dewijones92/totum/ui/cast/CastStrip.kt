package com.dewijones92.totum.ui.cast

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTag
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.dewijones92.totum.R
import com.dewijones92.totum.domain.MediaItem
import com.dewijones92.totum.domain.QualityLabel
import com.dewijones92.totum.domain.pictureHeightName
import com.dewijones92.totum.domain.plainName
import com.dewijones92.totum.playback.CastProblem
import com.dewijones92.totum.playback.CastStage
import com.dewijones92.totum.playback.CastVolume
import com.dewijones92.totum.playback.PlaybackController
import com.dewijones92.totum.playback.PlaybackState
import com.dewijones92.totum.ui.common.LocalItemActions
import com.dewijones92.totum.ui.common.LocalSoundToSaveData
import com.dewijones92.totum.ui.common.PlayerStrip
import com.dewijones92.totum.ui.common.rememberField

@Composable
fun CastStrip(state: PlaybackState, modifier: Modifier = Modifier, actions: @Composable () -> Unit = {}) {
    if (!state.onCastDevice && state.castDeviceName == null) return
    val control = LocalScreenControl.current
    val nearby = LocalNearbyDevices.current
    val nearbyName = control?.nearbyDeviceName?.collectAsStateWithLifecycle()?.value
    val nearbyProblem = control?.nearbyProblem?.collectAsStateWithLifecycle()?.value
    val vpnBlocking = nearby?.vpnBlockingLan?.collectAsStateWithLifecycle()?.value == true
    val device = state.castDeviceName ?: stringResource(R.string.cast_strip_unnamed_device)
    PlayerStrip(CAST_STRIP_TAG, modifier) {
        Column(Modifier.padding(start = 12.dp, end = 4.dp, top = 4.dp, bottom = 4.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    stringResource(R.string.cast_strip_casting, device),
                    style = MaterialTheme.typography.labelLarge,
                    modifier = Modifier.weight(1f),
                )
                actions()
                if (nearbyName != null && control != null) {
                    TextButton(
                        onClick = { nearby?.disconnect() ?: control.disconnectNearby() },
                        modifier = Modifier.semantics { testTag = NEARBY_DISCONNECT_TAG },
                    ) {
                        Text(stringResource(R.string.nearby_back_to_phone))
                    }
                }
                ScreenButton()
                CastButton(modifier = Modifier.size(CAST_BUTTON_SIZE))
            }
            if (state.castProblem == CastProblem.VPN_IN_THE_WAY || (nearbyName != null && vpnBlocking)) {
                CastVpnWarningCard(
                    device = device,
                    modifier = Modifier.padding(end = 8.dp, top = 4.dp, bottom = 6.dp),
                )
            }
            CastStripDetails(state, device, nearbyProblem)
        }
    }
}

@Composable
private fun SoundToSaveDataLine(item: MediaItem) {
    val actions = LocalItemActions.current
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            stringResource(R.string.cast_strip_saving_data),
            style = MaterialTheme.typography.bodySmall,
            modifier = Modifier.weight(1f),
        )
        if (actions != null) {
            TextButton(
                onClick = { actions.watch(item) },
                modifier = Modifier.semantics { testTag = SHOW_THE_PICTURE_TAG },
            ) {
                Text(stringResource(R.string.cast_strip_show_picture))
            }
        }
    }
}

@Composable
private fun CastStripDetails(state: PlaybackState, device: String, nearbyProblem: String?) {
    LocalSoundToSaveData.current?.takeIf { it.id == state.itemId }?.let { SoundToSaveDataLine(it) }
    state.castStage?.let { stage -> CastStageLine(stage, state.castStagePercent, device) }
    CastQualityLine(state, device)
    state.castVolume?.let { volume -> CastVolumeRow(volume, device) }
    state.castDroppedFrom?.let {
        val now = state.castVideoHeight?.let { height -> QualityLabel(height, state.castVideoCodec).text }
        Text(
            stringResource(R.string.cast_strip_stepped_down, now ?: stringResource(R.string.cast_strip_lower)),
            style = MaterialTheme.typography.bodySmall,
            modifier = Modifier.padding(end = 8.dp, bottom = 6.dp),
        )
    }
    state.castCodecStep?.let { step ->
        Text(
            stringResource(
                R.string.cast_strip_codec_step,
                device,
                step.from.plainName,
                step.to?.plainName ?: stringResource(R.string.cast_strip_another_codec),
            ),
            style = MaterialTheme.typography.bodySmall,
            modifier = Modifier.padding(end = 8.dp, bottom = 6.dp),
        )
    }
    state.castProblem?.takeIf { it != CastProblem.VPN_IN_THE_WAY }?.let { problem ->
        Text(
            stringResource(problem.wording(), device),
            style = MaterialTheme.typography.bodySmall,
            modifier = Modifier.padding(end = 8.dp, bottom = 6.dp),
        )
    }
    state.castFailure?.let { reason ->
        Text(
            stringResource(R.string.cast_strip_could_not_start, device, state.title, reason),
            style = MaterialTheme.typography.bodySmall,
            modifier = Modifier.padding(end = 8.dp, bottom = 6.dp),
        )
    }
    if (state.castFailure == null && nearbyProblem != null) {
        Text(
            nearbyProblem,
            style = MaterialTheme.typography.bodySmall,
            modifier = Modifier.padding(end = 8.dp, bottom = 6.dp),
        )
    }
    state.castVideoRefused?.let { what ->
        Text(
            stringResource(R.string.cast_strip_sound_only, device, what),
            style = MaterialTheme.typography.bodySmall,
            modifier = Modifier.padding(end = 8.dp, bottom = 6.dp),
        )
    }
}

@Composable
private fun CastQualityLine(state: PlaybackState, device: String) {
    val height = state.castFetchHeight ?: state.castVideoHeight ?: return
    val best = state.castVideoHeight
    val shown = QualityLabel(height, state.castVideoCodec.takeIf { height == best }).text
    Text(
        if (best != null && best > height) {
            stringResource(R.string.cast_strip_quality_climbing, shown, device, pictureHeightName(best))
        } else {
            stringResource(R.string.cast_strip_quality, shown, device)
        },
        style = MaterialTheme.typography.bodySmall,
        modifier = Modifier.padding(end = 8.dp, bottom = 6.dp),
    )
}

@Composable
private fun CastVolumeRow(volume: CastVolume, device: String) {
    val control = LocalScreenControl.current ?: return
    var dragging by remember { mutableStateOf<Float?>(null) }
    val shown = dragging ?: volume.fraction
    Column(Modifier.padding(end = 8.dp, bottom = 2.dp).semantics { testTag = CAST_VOLUME_TAG }) {
        Text(
            if (volume.muted && dragging == null) {
                stringResource(R.string.cast_strip_muted, device)
            } else {
                stringResource(R.string.cast_strip_volume, Math.round(shown * PERCENT), device)
            },
            style = MaterialTheme.typography.bodySmall,
        )
        Slider(
            value = shown,
            onValueChange = {
                dragging = it
                control.setCastVolume(it)
            },
            onValueChangeFinished = { dragging = null },
            steps = (volume.max - 1).coerceAtLeast(0),
        )
    }
}

@Composable
private fun CastStageLine(stage: CastStage, percent: Int?, device: String) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier.padding(end = 8.dp, bottom = 6.dp).semantics { testTag = CAST_STAGE_TAG },
    ) {
        if (percent == null) {
            CircularProgressIndicator(modifier = Modifier.size(STAGE_SPINNER), strokeWidth = 2.dp)
        } else {
            CircularProgressIndicator(
                progress = { percent / PERCENT },
                modifier = Modifier.size(STAGE_SPINNER),
                strokeWidth = 2.dp
            )
        }
        Text(
            when (stage) {
                CastStage.PREPARING -> stringResource(R.string.cast_strip_stage_preparing, device)
                CastStage.REPACKAGING -> stringResource(R.string.cast_strip_stage_repackaging, device, percent ?: 0)
                CastStage.TV_STARTING -> stringResource(R.string.cast_strip_stage_starting, device)
            },
            style = MaterialTheme.typography.bodyMedium,
        )
    }
}

const val CAST_STAGE_TAG: String = "cast-stage"
const val CAST_VOLUME_TAG: String = "cast-volume"
private val STAGE_SPINNER = 18.dp
private const val PERCENT = 100f

const val CAST_STRIP_TAG: String = "cast-strip"
const val NEARBY_DISCONNECT_TAG: String = "nearby-disconnect"
const val SHOW_THE_PICTURE_TAG: String = "show-the-picture"
private val CAST_BUTTON_SIZE = 40.dp

@Composable
fun rememberCastingTo(controller: PlaybackController): String? {
    val unnamed = stringResource(R.string.cast_strip_unnamed_device)
    val device by controller.castDevice.collectAsStateWithLifecycle()
    val remote by controller.rememberField { it?.onCastDevice == true }
    return device ?: unnamed.takeIf { remote }
}

private fun CastProblem.wording(): Int = when (this) {
    CastProblem.NO_ADDRESS -> R.string.cast_strip_no_address
    CastProblem.TV_NOT_FETCHING -> R.string.cast_strip_not_fetching
    CastProblem.VPN_IN_THE_WAY -> R.string.cast_strip_vpn
    CastProblem.SOUND_UNDECODABLE -> R.string.cast_strip_sound_undecodable
}
