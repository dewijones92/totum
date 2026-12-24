package com.dewijones92.totum.ui.queue

import android.content.Context
import android.widget.Toast
import androidx.compose.material3.SnackbarDuration
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import com.dewijones92.totum.R
import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.data.targets.TargetAction
import com.dewijones92.totum.data.targets.TargetControl
import com.dewijones92.totum.data.targets.TargetState
import com.dewijones92.totum.domain.ItemShields
import com.dewijones92.totum.domain.MediaItem
import com.dewijones92.totum.domain.titleOf
import com.dewijones92.totum.queue.PHONE_QUEUE
import com.dewijones92.totum.queue.PlaybackQueue
import com.dewijones92.totum.queue.placeCurrentAfter
import com.dewijones92.totum.queue.undoSort
import com.dewijones92.totum.targets.TargetsRepository
import com.dewijones92.totum.ui.common.SnackbarOffers

@Composable
internal fun rememberPlayingAfterThisOnPhone(queue: PlaybackQueue, offers: SnackbarOffers?): (MediaItem) -> Unit {
    val context = LocalContext.current
    val resources = LocalResources.current
    val undoLabel = stringResource(R.string.queue_undo)
    return remember(queue, offers, context, resources, undoLabel) {
        {
                anchor ->
            val done = queue.placeCurrentAfter(anchor.id, PHONE_QUEUE, "the row's menu")
            if (done.moved) {
                val message = resources.getString(R.string.queue_playing_after_done, ItemShields.titleOf(anchor))
                offers.offerWithUndo(context, message, undoLabel, "the playing item after ${anchor.id.value}") {
                    if (!queue.undoSort(done.undo)) {
                        context.toast(resources.getString(R.string.queue_playing_after_undo_refused))
                    }
                }
            } else {
                Diag.log(
                    "queue",
                    "dewidebug put the playing item after ${anchor.id.value}: nothing moved (${done.why})",
                )
                context.toast(resources.getString(R.string.queue_playing_after_refused))
            }
        }
    }
}

@Composable
internal fun rememberPlayingAfterThisOnTarget(
    targets: TargetsRepository,
    offers: SnackbarOffers?,
): (TargetState, MediaItem) -> Unit {
    val context = LocalContext.current
    val resources = LocalResources.current
    val undoLabel = stringResource(R.string.queue_undo)
    return remember(targets, offers, context, resources, undoLabel) {
        {
                deck, anchor ->
            val playing = deck.current?.item?.itemId
            val before = deck.entries.map { it.item.itemId }
            val id = deck.target.id
            if (playing == null) {
                Diag.log(
                    "queue",
                    "dewidebug put the playing item after ${anchor.id.value} on $id: nothing is playing there, " +
                        "so nothing was sent",
                )
                context.toast(resources.getString(R.string.queue_playing_after_refused))
            } else {
                Diag.log(
                    "queue",
                    "dewidebug put the playing item after ${anchor.id.value} on $id: sending it " +
                        "[playing=$playing at=${deck.at} entries=${before.size}]",
                )
                targets.act(
                    id,
                    TargetControl(TargetAction.PLACE_CURRENT_AFTER, itemId = anchor.id.value, playingId = playing),
                )
                val message = resources.getString(R.string.queue_playing_after_done, ItemShields.titleOf(anchor))
                offers.offerWithUndo(context, message, undoLabel, "the playing item after ${anchor.id.value} on $id") {
                    targets.act(id, TargetControl(TargetAction.RESTORE_ORDER, itemIds = before))
                }
            }
        }
    }
}

private fun SnackbarOffers?.offerWithUndo(
    context: Context,
    message: String,
    undoLabel: String,
    what: String,
    undo: () -> Unit,
) {
    if (this == null) {
        Diag.log("queue", "dewidebug $what: no snackbar here, so a toast says it and there is no undo")
        context.toast(message)
        return
    }
    offer(message, undoLabel, "queue", SnackbarDuration.Long) {
        Diag.log("queue", "dewidebug $what: undo asked")
        undo()
    }
}

private fun Context.toast(text: String) = Toast.makeText(this, text, Toast.LENGTH_LONG).show()
