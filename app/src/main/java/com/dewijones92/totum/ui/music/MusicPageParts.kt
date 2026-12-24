package com.dewijones92.totum.ui.music

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PushPin
import androidx.compose.material.icons.outlined.AddToHomeScreen
import androidx.compose.material.icons.outlined.PushPin
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.dewijones92.totum.R
import com.dewijones92.totum.domain.MediaItem
import com.dewijones92.totum.pins.Pin
import com.dewijones92.totum.ui.common.LocalPins
import com.dewijones92.totum.ui.common.SelectableMediaList

@Composable
internal fun MusicLoading() {
    Box(Modifier.fillMaxWidth().padding(32.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
}

@Composable
internal fun MusicFailed(onRetry: () -> Unit, extra: (@Composable () -> Unit)? = null) {
    Column(Modifier.fillMaxWidth().padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Text(stringResource(R.string.music_could_not_load), style = MaterialTheme.typography.bodyLarge)
        TextButton(onClick = onRetry) { Text(stringResource(R.string.music_retry)) }
        extra?.invoke()
    }
}

@Composable
internal fun MusicSectionTitle(text: String, modifier: Modifier = Modifier) {
    Text(
        text = text,
        style = MaterialTheme.typography.titleMedium,
        modifier = modifier.padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 4.dp),
    )
}

@Composable
internal fun MusicSubTitle(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 2.dp),
    )
}

@Composable
internal fun SelectableSongs(
    place: String,
    songs: List<MediaItem>,
    shown: List<MediaItem>,
    modifier: Modifier = Modifier,
    key: Any? = null,
    content: @Composable () -> Unit,
) = SelectableMediaList(
    place,
    songs,
    shown,
    { it },
    modifier,
    key = key,
    downloadAudioOnly = true,
    content = content,
)

internal data class MusicButton(
    val labelRes: Int,
    val icon: ImageVector,
    val primary: Boolean = false,
    val enabled: Boolean = true,
    val tag: String? = null,
    val onClick: () -> Unit,
)

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun MusicButtons(buttons: List<MusicButton>) {
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
    ) {
        buttons.forEach { button ->
            val content: @Composable () -> Unit = {
                Icon(button.icon, contentDescription = null, modifier = Modifier.padding(end = 6.dp))
                Text(stringResource(button.labelRes))
            }
            val modifier = button.tag?.let { Modifier.testTag(it) } ?: Modifier
            if (button.primary) {
                Button(onClick = button.onClick, enabled = button.enabled, modifier = modifier) { content() }
            } else {
                FilledTonalButton(onClick = button.onClick, enabled = button.enabled, modifier = modifier) { content() }
            }
        }
    }
}

@Composable
internal fun AboutText(text: String?) {
    if (text.isNullOrBlank()) return
    var open by rememberSaveable(text) { mutableStateOf(false) }
    TextButton(onClick = { open = !open }, modifier = Modifier.padding(horizontal = 8.dp)) {
        Text(stringResource(if (open) R.string.music_about_hide else R.string.music_about))
    }
    if (open) {
        Text(
            text = text,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 16.dp),
        )
    }
}

@Composable
internal fun pinButtons(pin: Pin): List<MusicButton> {
    val pins = LocalPins.current ?: return emptyList()
    val pinned = pins.isPinned(pin.key)
    return listOf(
        MusicButton(
            if (pinned) R.string.pin_unpin else R.string.pin_pin,
            if (pinned) Icons.Filled.PushPin else Icons.Outlined.PushPin
        ) {
            pins.toggle(pin)
        },
        MusicButton(R.string.pin_home, Icons.Outlined.AddToHomeScreen) { pins.addToHomeScreen(pin) },
    )
}
