package com.dewijones92.totum.ui.common

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.dewijones92.totum.R
import com.dewijones92.totum.playback.PlaybackState
import com.dewijones92.totum.playback.QueueStays
import com.dewijones92.totum.ui.cast.SentenceBesideButtons
import com.dewijones92.totum.ui.cast.hasCastStrip

internal val LocalQueueStays = staticCompositionLocalOf<QueueStays?> { null }

/** The item is over and only auto-play next holds the queue back: says so, with the way to go on. */
@Composable
internal fun QueueStaysLine(state: PlaybackState) {
    val stays = queueStaysAt(state) ?: return
    SentenceBesideButtons(
        sentence = { Text(stringResource(R.string.queue_stays), style = MaterialTheme.typography.bodySmall) },
        buttons = {
            TextButton(onClick = stays::turnOnAndGoOn, modifier = Modifier.testTag(QUEUE_GOES_ON_TAG)) {
                Text(stringResource(R.string.queue_stays_go_on))
            }
        },
    )
}

/** The same where nothing is cast. The card of a device has the line in it. */
@Composable
internal fun QueueStaysStrip(state: PlaybackState, modifier: Modifier = Modifier) {
    if (state.hasCastStrip || queueStaysAt(state) == null) return
    PlayerStrip(QUEUE_STAYS_STRIP_TAG, modifier) {
        Box(Modifier.padding(start = 12.dp, end = 4.dp, top = 4.dp, bottom = 4.dp)) { QueueStaysLine(state) }
    }
}

@Composable
private fun queueStaysAt(state: PlaybackState): QueueStays? {
    val stays = LocalQueueStays.current ?: return null
    val after by stays.after.collectAsStateWithLifecycle()
    return stays.takeIf { state.hasEnded && after == state.itemId }
}

const val QUEUE_STAYS_STRIP_TAG: String = "queue-stays-strip"
const val QUEUE_GOES_ON_TAG: String = "queue-goes-on"
