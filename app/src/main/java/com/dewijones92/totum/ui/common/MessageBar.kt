package com.dewijones92.totum.ui.common

import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import com.dewijones92.totum.tell.Teller

/** A window of its own, such as a sheet or a page outside the shell: it shows the messages of [teller]. */
@Composable
internal fun MessagesHere(teller: Teller, modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    val place = rememberMessagePlace(teller)
    CompositionLocalProvider(LocalSnackbarOffers provides rememberSnackbarOffers(teller)) {
        Box(modifier) {
            content()
            MessageBar(teller, place, Modifier.align(Alignment.BottomCenter))
        }
    }
}

/** For a page that is opened inside the shell, which shows its messages there, and also on its own. */
@Composable
internal fun MessagesHereOutsideTheShell(
    teller: Teller?,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    if (LocalSnackbarOffers.current == null) {
        MessagesHere(teller ?: rememberTellerOfThisPage(), modifier, content)
    } else {
        Box(modifier) { content() }
    }
}

@Composable
private fun rememberTellerOfThisPage(): Teller {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    return remember(context, scope) { Teller.onThePhone(context, scope) }
}
