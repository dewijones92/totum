package com.dewijones92.totum.ui.player

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.WatchLater
import androidx.compose.material.icons.outlined.WatchLater
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonColors
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import com.dewijones92.totum.R

/** Filled when the video is saved, an outline when it is not, and a question mark beside it while nobody knows. */
@Composable
internal fun WatchLaterButton(actions: WatchActions, colors: IconButtonColors) {
    val saved = actions.watchLater.saved
    val notKnown = stringResource(R.string.watch_later_not_known)
    LaunchedEffect(actions.watchLater == WatchLaterMark.NOT_READ) { actions.onWatchLaterSeen() }
    FilledTonalIconButton(
        onClick = actions.onToggleWatchLater,
        colors = colors,
        modifier = Modifier.semantics { if (saved == null) stateDescription = notKnown },
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(
                imageVector = if (saved == true) Icons.Filled.WatchLater else Icons.Outlined.WatchLater,
                contentDescription = stringResource(
                    if (saved == true) R.string.watch_later_take_out else R.string.watch_later_save,
                ),
                modifier = Modifier.size(18.dp),
            )
            if (saved == null) {
                Text("?", Modifier.clearAndSetSemantics {}, style = MaterialTheme.typography.labelMedium)
            }
        }
    }
}
