package com.dewijones92.totum.ui.common

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.BookmarkAdd
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.dewijones92.totum.R
import com.dewijones92.totum.domain.MediaItem
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.canonicalItemId
import com.dewijones92.totum.ui.player.ControlTile
import kotlin.time.Duration.Companion.milliseconds

@Composable
internal fun MomentTile(itemId: MediaItemId, modifier: Modifier = Modifier) {
    val host = LocalMoments.current ?: return
    val held by host.moments.all.collectAsStateWithLifecycle()
    val wanted = canonicalItemId(itemId.value)
    val count = held.count { it.itemId == wanted }
    ControlTile(
        icon = Icons.Outlined.BookmarkAdd,
        label = stringResource(R.string.moment_save),
        shortLabel = stringResource(R.string.moment_save_short),
        value = if (count > 0) count.toString() else null,
        active = false,
        onClick = host.save,
        modifier = modifier,
    )
}

@Composable
internal fun MomentsList(item: MediaItem, modifier: Modifier = Modifier) {
    val host = LocalMoments.current ?: return
    val held by host.moments.all.collectAsStateWithLifecycle()
    val wanted = canonicalItemId(item.id.value)
    val mine = held.filter { it.itemId == wanted }.sortedBy { it.positionMs }
    if (mine.isEmpty()) return
    val offers = LocalSnackbarOffers.current
    val removed = stringResource(R.string.moment_removed)
    val undo = stringResource(R.string.undo)
    Column(modifier = modifier.fillMaxWidth()) {
        Text(
            text = stringResource(R.string.moments_title),
            style = MaterialTheme.typography.titleLarge,
            modifier = Modifier.padding(bottom = 8.dp),
        )
        mine.forEach { moment ->
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { host.play(item, moment) }
                    .padding(vertical = 2.dp),
            ) {
                Text(
                    text = formatClock(moment.positionMs.milliseconds),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary,
                )
                Spacer(Modifier.width(12.dp))
                Text(
                    text = moment.label,
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.weight(1f),
                )
                IconButton(
                    onClick = {
                        host.moments.remove(moment.id, "the moments list")?.let { gone ->
                            offers?.offer(removed, undo, "moments", SnackbarDuration.Long) {
                                host.moments.restore(gone, "undo of a removal")
                            }
                        }
                    },
                ) {
                    Icon(Icons.Outlined.Close, contentDescription = stringResource(R.string.moment_remove))
                }
            }
        }
    }
}
