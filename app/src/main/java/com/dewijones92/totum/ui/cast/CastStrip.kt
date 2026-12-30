package com.dewijones92.totum.ui.cast

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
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
import com.dewijones92.totum.domain.sending.Reason
import com.dewijones92.totum.domain.sending.Sending
import com.dewijones92.totum.domain.sending.failure
import com.dewijones92.totum.playback.CastVolume
import com.dewijones92.totum.playback.PlaybackController
import com.dewijones92.totum.playback.PlaybackState
import com.dewijones92.totum.playback.cast.control.SoundSent
import com.dewijones92.totum.playback.isLoading
import com.dewijones92.totum.ui.common.Fold
import com.dewijones92.totum.ui.common.FoldAway
import com.dewijones92.totum.ui.common.LocalFolds
import com.dewijones92.totum.ui.common.LocalItemActions
import com.dewijones92.totum.ui.common.LocalSoundToSaveData
import com.dewijones92.totum.ui.common.PlayerStrip
import com.dewijones92.totum.ui.common.QueueStaysLine
import com.dewijones92.totum.ui.common.rememberField

internal val PlaybackState.hasCastStrip: Boolean get() = onCastDevice || castDeviceName != null

/** [whole] is for the place with room for the card. Elsewhere it is one sentence, and a tap opens the player. */
@Composable
fun CastStrip(
    state: PlaybackState,
    modifier: Modifier = Modifier,
    whole: Boolean = false,
    actions: @Composable () -> Unit = {},
) {
    if (!state.hasCastStrip) return
    val device = state.castDeviceName ?: stringResource(R.string.cast_strip_unnamed_device)
    val words = rememberSendingWords()
    val folds = LocalFolds.current
    val opened by folds.open.collectAsStateWithLifecycle()
    val sending = state.sending
    val canOpen = whole && sending != null
    val open = canOpen && Fold.SENDING in opened
    val paused = !state.isPlaying && !state.isLoading()
    PlayerStrip(CAST_STRIP_TAG, modifier) {
        Column(Modifier.padding(start = 12.dp, end = 4.dp, top = 4.dp, bottom = 4.dp)) {
            SentenceBesideButtons(
                sentence = {
                    SendingSentence(
                        words = sending?.let { words.sentence(it, paused) }
                            ?: stringResource(R.string.cast_strip_casting, device),
                        open = open,
                        onToggle = { folds.set(Fold.SENDING, !open) }.takeIf { canOpen },
                    )
                },
                buttons = { StripButtons(actions) },
            )
            QueueStaysLine(state)
            SoundToSaveData(state, words, paused)
            WhatIsInTheWay(sending, words, device, sayWhy = whole)
            state.castVolume?.let { volume -> CastVolumeRow(volume, device, folds = !whole) }
            if (open && sending != null) {
                SendingDetails(
                    sending,
                    words,
                    paused,
                    Modifier.padding(end = 8.dp, top = 4.dp, bottom = 6.dp),
                    onSound = soundChooser(),
                )
            }
        }
    }
}

/** Only the phone itself can send it again with another sound, so only for a device it sends to. */
@Composable
private fun soundChooser(): ((SoundSent) -> Unit)? {
    val control = LocalScreenControl.current ?: return null
    val nearbyName by control.nearbyDeviceName.collectAsStateWithLifecycle()
    return if (nearbyName == null) null else control::chooseNearbySound
}

/** Why there is no picture, and the way to get it. The reason is left out while the sentence above says it. */
@Composable
private fun SoundToSaveData(state: PlaybackState, words: SendingWords, paused: Boolean) {
    val item = LocalSoundToSaveData.current?.takeIf { it.id == state.itemId } ?: return
    val saidAbove = state.sending?.let { words.saysDataIsSaved(it, paused) } == true
    val actions = LocalItemActions.current
    val reason: @Composable () -> Unit = { StripLine(stringResource(R.string.cast_strip_saving_data)) }
    when {
        actions == null -> if (!saidAbove) reason()
        saidAbove -> ShowThePicture { actions.watch(item) }
        else -> SentenceBesideButtons(sentence = reason, buttons = { ShowThePicture { actions.watch(item) } })
    }
}

@Composable
private fun ShowThePicture(onClick: () -> Unit) {
    TextButton(onClick = onClick, modifier = Modifier.semantics { testTag = SHOW_THE_PICTURE_TAG }) {
        Text(stringResource(R.string.cast_strip_show_picture))
    }
}

@Composable
private fun StripButtons(actions: @Composable () -> Unit) {
    val control = LocalScreenControl.current
    val nearby = LocalNearbyDevices.current
    val nearbyName = control?.nearbyDeviceName?.collectAsStateWithLifecycle()?.value
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        actions()
        if (nearbyName != null && control != null) {
            BackToThePhone { nearby?.disconnect() ?: control.disconnectNearby() }
        }
        ScreenButton()
        CastButton(modifier = Modifier.size(CAST_BUTTON_SIZE))
    }
}

/** What stops it, with what can be done about it. */
@Composable
private fun WhatIsInTheWay(sending: Sending?, words: SendingWords, device: String, sayWhy: Boolean) {
    val control = LocalScreenControl.current
    val nearby = LocalNearbyDevices.current
    val onNearby = control?.nearbyDeviceName?.collectAsStateWithLifecycle()?.value != null
    val problem = control?.nearbyProblem?.collectAsStateWithLifecycle()?.value
    val vpnBlocking = nearby?.vpnBlockingLan?.collectAsStateWithLifecycle()?.value == true
    val failed = sending?.failure
    val stoppedByVpn = failed?.reason == Reason.VPN_IN_THE_WAY
    if (stoppedByVpn || (onNearby && vpnBlocking)) {
        CastVpnWarningCard(device = device, modifier = Modifier.padding(end = 8.dp, top = 4.dp, bottom = 6.dp))
    }
    when {
        failed == null -> problem?.let { StripLine(it) }
        sayWhy && !stoppedByVpn -> StripLine(words.why(failed, device, withAdvice = true))
    }
}

@Composable
private fun BackToThePhone(onClick: () -> Unit) {
    TextButton(onClick = onClick, modifier = Modifier.semantics { testTag = NEARBY_DISCONNECT_TAG }) {
        Text(stringResource(R.string.nearby_back_to_phone))
    }
}

@Composable
private fun StripLine(words: String) {
    Text(
        words,
        style = MaterialTheme.typography.bodySmall,
        modifier = Modifier.padding(end = 8.dp, bottom = 6.dp),
    )
}

@Composable
private fun CastVolumeRow(volume: CastVolume, device: String, folds: Boolean) {
    val control = LocalScreenControl.current ?: return
    var dragging by remember { mutableStateOf<Float?>(null) }
    val shown = dragging ?: volume.fraction
    val words: @Composable (Modifier) -> Unit = { place ->
        Text(
            if (volume.muted && dragging == null) {
                stringResource(R.string.cast_strip_muted, device)
            } else {
                stringResource(R.string.cast_strip_volume, Math.round(shown * PERCENT), device)
            },
            style = MaterialTheme.typography.bodySmall,
            modifier = place,
        )
    }
    val slider = @Composable {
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
    val row = Modifier.padding(end = 8.dp, bottom = 2.dp).semantics { testTag = CAST_VOLUME_TAG }
    if (folds) {
        FoldAway(Fold.CAST_VOLUME, row, line = words) { slider() }
    } else {
        Column(row) {
            words(Modifier)
            slider()
        }
    }
}

const val CAST_VOLUME_TAG: String = "cast-volume"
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
