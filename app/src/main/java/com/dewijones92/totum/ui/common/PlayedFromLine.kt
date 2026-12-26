package com.dewijones92.totum.ui.common

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import com.dewijones92.totum.common.DeviceWord
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.PlayedFrom

internal val LocalPlayedFrom =
    staticCompositionLocalOf<State<Pair<MediaItemId, PlayedFrom>?>> { mutableStateOf(null) }

@Composable
internal fun playedFromOf(id: MediaItemId): PlayedFrom? {
    val latest = LocalPlayedFrom.current
    return remember(latest, id) { derivedStateOf { latest.value?.takeIf { it.first == id }?.second } }.value
}

internal fun PlayedFrom.words(): String = when (this) {
    PlayedFrom.PHONE -> "📱 Playing from the copy on ${DeviceWord.thisDevice}"
    PlayedFrom.PI -> "🏠 Playing from the Pi"
    PlayedFrom.STREAM -> "🌐 Streaming"
}

@Composable
internal fun PlayedFromLine(id: MediaItemId, modifier: Modifier = Modifier) {
    val from = playedFromOf(id) ?: return
    Text(
        text = from.words(),
        style = MaterialTheme.typography.labelMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = modifier.testTag(PLAYED_FROM_TAG),
    )
}

const val PLAYED_FROM_TAG = "played-from"
