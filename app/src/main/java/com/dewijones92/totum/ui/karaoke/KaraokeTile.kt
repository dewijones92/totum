package com.dewijones92.totum.ui.karaoke

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.dewijones92.totum.R
import com.dewijones92.totum.karaoke.Karaoke

/** Only there once a page is set. */
@Composable
internal fun KaraokeTile(karaoke: Karaoke, onOpen: () -> Unit) {
    val settings by karaoke.settings.collectAsStateWithLifecycle()
    if (!settings.isOn) return
    Surface(
        onClick = onOpen,
        color = MaterialTheme.colorScheme.tertiaryContainer,
        shape = MaterialTheme.shapes.large,
        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp).fillMaxWidth().testTag(KARAOKE_TILE_TAG),
    ) {
        Column(Modifier.padding(16.dp)) {
            Text(stringResource(R.string.karaoke_title), style = MaterialTheme.typography.titleMedium)
            Text(
                stringResource(R.string.karaoke_tile_detail),
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.padding(top = 4.dp),
            )
        }
    }
}

const val KARAOKE_TILE_TAG = "library-karaoke-tile"
