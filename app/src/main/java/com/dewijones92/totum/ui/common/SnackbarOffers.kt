package com.dewijones92.totum.ui.common

import androidx.compose.material3.SnackbarDuration
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.staticCompositionLocalOf
import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.tell.Message
import com.dewijones92.totum.tell.MessageButton
import com.dewijones92.totum.tell.Teller

/** What the rows and pages offer with a button, such as Undo, told through the one [Teller]. */
class SnackbarOffers(private val teller: Teller) {
    fun offer(
        message: String,
        actionLabel: String?,
        tag: String,
        duration: SnackbarDuration = SnackbarDuration.Short,
        onAction: () -> Unit = {},
    ) {
        Diag.log(tag, "dewidebug told \"$message\" ($actionLabel)")
        teller.tell(Message.Plain(message, tag, actionLabel?.let { MessageButton(it, duration.atLeastMs, onAction) }))
    }

    fun failed(message: String, tag: String) {
        Diag.log(tag, "dewidebug told \"$message\"")
        teller.failed(message, tag)
    }
}

private val SnackbarDuration.atLeastMs: Long
    get() = if (this == SnackbarDuration.Short) OFFER_MS else LONG_OFFER_MS

private const val OFFER_MS = 4_000L

/** How long a button stays that is easily missed, or whose loss would be felt. */
internal const val LONG_OFFER_MS = 10_000L

val LocalSnackbarOffers = staticCompositionLocalOf<SnackbarOffers?> { null }

@Composable
fun rememberSnackbarOffers(teller: Teller): SnackbarOffers = remember(teller) { SnackbarOffers(teller) }

@Composable
fun <T, R : Any> rememberRemoveWithUndo(
    offers: SnackbarOffers?,
    undoLabel: String,
    tag: String,
    duration: SnackbarDuration = SnackbarDuration.Short,
    removedMessage: (R) -> String,
    remove: (T) -> R?,
    restore: (R) -> Unit,
): (T) -> Unit {
    val message by rememberUpdatedState(removedMessage)
    val removeNow by rememberUpdatedState(remove)
    val restoreNow by rememberUpdatedState(restore)
    return remember(offers, undoLabel, tag, duration) {
        {
                target: T ->
            val removed = removeNow(target)
            if (removed == null) {
                Diag.log(tag, "dewidebug remove: nothing was removed, so no undo is offered")
            } else if (offers == null) {
                Diag.log(tag, "dewidebug removed with no snackbar host here, so no undo is offered")
            } else {
                offers.offer(message(removed), undoLabel, tag, duration) { restoreNow(removed) }
            }
        }
    }
}
