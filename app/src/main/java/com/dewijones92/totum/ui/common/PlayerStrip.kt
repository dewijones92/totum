package com.dewijones92.totum.ui.common

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTag
import androidx.compose.ui.unit.dp
import com.dewijones92.totum.R
import com.dewijones92.totum.playback.PlaybackState

/**
 * What stands in the brand's orange elsewhere, a button for example, takes the colour of the words on a strip: orange on
 * its blue is hard to read (2.3 to 1 in the light, where text needs 4.5).
 */
internal fun ColorScheme.onAStrip(): ColorScheme =
    copy(primary = onSecondaryContainer, onPrimary = secondaryContainer)

@Composable
internal fun PlayerStrip(tag: String, modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    Surface(
        color = MaterialTheme.colorScheme.secondaryContainer,
        contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
        shape = RoundedCornerShape(12.dp),
        modifier = modifier
            .fillMaxWidth()
            .semantics { testTag = tag },
    ) {
        MaterialTheme(colorScheme = remember(scheme) { scheme.onAStrip() }, content = content)
    }
}

@Composable
internal fun NoSoundStrip(state: PlaybackState, modifier: Modifier = Modifier) {
    val format = state.undecodableSound ?: return
    PlayerStrip(NO_SOUND_STRIP_TAG, modifier) {
        Text(
            stringResource(R.string.sound_no_decoder_strip, format),
            style = MaterialTheme.typography.bodySmall,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
        )
    }
}

const val NO_SOUND_STRIP_TAG: String = "no-sound-strip"
