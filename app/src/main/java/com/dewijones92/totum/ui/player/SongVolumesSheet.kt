package com.dewijones92.totum.ui.player

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import com.dewijones92.totum.R
import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.karaoke.PartsState
import com.dewijones92.totum.karaoke.SongPart
import com.dewijones92.totum.karaoke.TrackVolumes
import com.dewijones92.totum.karaoke.TracksProblem

@Composable
internal fun SongVolumesTile(volumes: VolumesControl, modifier: Modifier = Modifier) {
    var open by remember { mutableStateOf(false) }
    if (open) SongVolumesSheet(volumes) { open = false }
    ControlTile(
        icon = Icons.Outlined.Tune,
        label = stringResource(R.string.karaoke_volumes),
        value = null,
        active = volumes.changed,
        onClick = { open = true },
        modifier = modifier,
    )
}

/** How loud each part of the song is (ADR 322). A change is heard while the finger is still on the slider. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SongVolumesSheet(volumes: VolumesControl, onDismiss: () -> Unit) {
    LaunchedEffect(Unit) { volumes.onLook() }
    // A sheet that closes under the finger does not tell that a slider was let go.
    val letGo by rememberUpdatedState(volumes.onLetGo)
    DisposableEffect(Unit) { onDispose { letGo() } }
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .testTag(SONG_VOLUMES_TAG)
                .verticalScroll(rememberScrollState())
                .padding(start = 24.dp, end = 24.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(stringResource(R.string.karaoke_volumes_title), style = MaterialTheme.typography.titleMedium)
            PartsNote(volumes.state, volumes.onLook)
            SongPart.entries.filter { it in volumes.parts }.forEach { part ->
                PartSlider(part, volumes.now.of(part), volumes.onLetGo) { volumes.onSet(volumes.now.with(part, it)) }
            }
            TextButton(
                onClick = {
                    volumes.onSet(null)
                    volumes.onLetGo()
                },
                enabled = volumes.changed,
            ) {
                Text(stringResource(R.string.karaoke_volumes_reset))
            }
        }
    }
}

@Composable
private fun PartsNote(state: PartsState?, onAgain: () -> Unit) {
    val words = when (state) {
        is PartsState.Coming -> stringResource(R.string.karaoke_parts_coming, percent(state.share))
        is PartsState.Failed -> stringResource(state.why.words())
        PartsState.Stopped -> stringResource(R.string.karaoke_parts_stopped)
        PartsState.Here, null -> return
    }
    Text(words, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    if (state !is PartsState.Coming) {
        TextButton(onClick = onAgain) { Text(stringResource(R.string.karaoke_retry)) }
    }
}

private fun TracksProblem.words(): Int = when (this) {
    TracksProblem.NOT_FETCHED -> R.string.karaoke_parts_not_fetched
    TracksProblem.NOT_DECODED -> R.string.karaoke_parts_not_decoded
    TracksProblem.NO_ROOM -> R.string.karaoke_parts_no_room
}

@Composable
private fun PartSlider(part: SongPart, volume: Float, onLetGo: () -> Unit, onChange: (Float) -> Unit) {
    val name = stringResource(part.words())
    val loud = stringResource(R.string.karaoke_percent, percent(volume))
    Column(Modifier.fillMaxWidth()) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(name, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
            Text(loud, style = MaterialTheme.typography.bodyLarge)
        }
        Slider(
            value = volume,
            onValueChange = onChange,
            onValueChangeFinished = {
                Diag.log("karaoke", "dewidebug a person turns the volume of $part")
                onLetGo()
            },
            modifier = Modifier.testTag(SONG_VOLUME_TAG + part.name).semantics {
                contentDescription = name
                stateDescription = loud
            },
        )
    }
}

private fun SongPart.words(): Int = when (this) {
    SongPart.VOICE -> R.string.karaoke_volume_voice
    SongPart.PIANO -> R.string.karaoke_volume_piano
    SongPart.GUIDE -> R.string.karaoke_volume_guide
}

private fun TrackVolumes.of(part: SongPart): Float = when (part) {
    SongPart.VOICE -> voice
    SongPart.PIANO -> piano
    SongPart.GUIDE -> guide
}

private fun TrackVolumes.with(part: SongPart, volume: Float): TrackVolumes = when (part) {
    SongPart.VOICE -> copy(voice = volume)
    SongPart.PIANO -> copy(piano = volume)
    SongPart.GUIDE -> copy(guide = volume)
}

private fun percent(share: Float): Int = (share * PERCENT).toInt()

private const val PERCENT = 100
internal const val SONG_VOLUMES_TAG = "song-volumes"
internal const val SONG_VOLUME_TAG = "song-volume-"
