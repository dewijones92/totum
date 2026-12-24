package com.dewijones92.totum.ui.queue

import androidx.compose.material3.SnackbarDuration
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import com.dewijones92.totum.R
import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.data.targets.TargetAction
import com.dewijones92.totum.data.targets.TargetControl
import com.dewijones92.totum.data.targets.TargetState
import com.dewijones92.totum.targets.TargetsRepository
import com.dewijones92.totum.ui.common.SnackbarOffers

private fun OrderPicks.finishedWithNothing(): Boolean {
    val none = ids.isEmpty()
    if (none) {
        Diag.log("queue", "dewidebug put in order on $queueName: Done with nothing numbered, the queue is unchanged")
        finish()
    }
    return none
}

internal class SentInOrder(val before: List<String>, val numbered: Int)

internal fun OrderPicks.doneOnTarget(targets: TargetsRepository, state: TargetState): SentInOrder? {
    if (finishedWithNothing()) return null
    val ids = finish()
    val before = state.entries.map { it.item.itemId }
    Diag.log(
        "queue",
        "dewidebug put in order on $queueName: sending ${ids.size} numbered to the device " +
            "[firstNumbered=${ids.take(SENT_LOGGED).joinToString()} entries=${before.size} at=${state.at}]",
    )
    targets.act(state.target.id, TargetControl(TargetAction.PLACE_IN_ORDER, itemIds = ids))
    return SentInOrder(before, ids.size)
}

@Composable
internal fun rememberRemoteOrderingDone(
    targets: TargetsRepository,
    picks: OrderPicks,
    state: TargetState,
    offers: SnackbarOffers?,
): () -> Unit {
    val resources = LocalResources.current
    val undoLabel = stringResource(R.string.queue_undo)
    val shown by rememberUpdatedState(state)
    return remember(targets, picks, offers, resources, undoLabel) {
        {
            val deck = shown
            val sent = picks.doneOnTarget(targets, deck)
            if (sent != null && offers == null) {
                Diag.log("queue", "dewidebug put in order on ${picks.queueName}: no snackbar here, so no undo")
            } else if (sent != null && offers != null) {
                val message = resources.getQuantityString(R.plurals.queue_in_order_done, sent.numbered, sent.numbered)
                offers.offer(message, undoLabel, "queue", SnackbarDuration.Long) {
                    Diag.log(
                        "queue",
                        "dewidebug put in order on ${picks.queueName}: undo asked, restoring ${sent.before.size} ids",
                    )
                    targets.act(deck.target.id, TargetControl(TargetAction.RESTORE_ORDER, itemIds = sent.before))
                }
            }
        }
    }
}

private const val SENT_LOGGED = 8
