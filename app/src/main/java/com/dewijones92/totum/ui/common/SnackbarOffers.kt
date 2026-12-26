package com.dewijones92.totum.ui.common

import androidx.compose.material3.SnackbarDuration
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.platform.LocalContext
import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.tell.Message
import com.dewijones92.totum.tell.MessageButton
import com.dewijones92.totum.tell.Teller
import com.dewijones92.totum.tell.Withdraws
import com.dewijones92.totum.tell.teller

/** What the rows and pages offer with a button, such as Undo, told through the one [Teller]. */
class SnackbarOffers(private val teller: Teller) : Withdraws by teller {
    fun offer(
        message: String,
        actionLabel: String?,
        tag: String,
        duration: SnackbarDuration = SnackbarDuration.Short,
        about: String? = null,
        onAction: () -> Unit = {},
    ) {
        Diag.log(tag, "dewidebug told \"$message\" ($actionLabel)")
        val button = actionLabel?.let { MessageButton(it, duration.atLeastMs, onAction) }
        teller.tell(Message.Plain(message, tag, button, about))
    }

    fun wentWell(message: String, tag: String) = offer(message, actionLabel = null, tag)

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

/** Tells what happened on this page: on its own bar, or as the app does where no page has one. */
@Composable
internal fun rememberTelling(): SnackbarOffers {
    val here = LocalSnackbarOffers.current
    val app = LocalContext.current.applicationContext
    return here ?: remember(app) { SnackbarOffers(app.teller) }
}

@Composable
fun rememberSnackbarOffers(teller: Teller): SnackbarOffers = remember(teller) { SnackbarOffers(teller) }

/**
 * [about] names what the Undo needs, where that can go away itself: whoever deletes it calls [Withdraws.withdraw] with
 * the same name, so that no Undo is offered which can do nothing.
 */
@Composable
fun <T, R : Any> rememberRemoveWithUndo(
    offers: SnackbarOffers?,
    undoLabel: String,
    tag: String,
    duration: SnackbarDuration = SnackbarDuration.Short,
    about: (R) -> String? = { null },
    removedMessage: (R) -> String,
    remove: (T) -> R?,
    restore: (R) -> Unit,
): (T) -> Unit {
    val message by rememberUpdatedState(removedMessage)
    val aboutNow by rememberUpdatedState(about)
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
                offers.offer(message(removed), undoLabel, tag, duration, aboutNow(removed)) { restoreNow(removed) }
            }
        }
    }
}
