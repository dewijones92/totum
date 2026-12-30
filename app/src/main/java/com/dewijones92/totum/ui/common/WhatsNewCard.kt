package com.dewijones92.totum.ui.common

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.dewijones92.totum.R
import com.dewijones92.totum.kidlock.KidLock
import com.dewijones92.totum.update.WhatsNew
import com.dewijones92.totum.update.WhatsNewCard

const val WHATS_NEW_CARD_TAG = "whats-new-card"
const val WHATS_NEW_ALL_TAG = "whats-new-all"

/** The card is a window of its own, which would lie over a locked screen: it waits until [kidLock] is off. */
@Composable
fun WhatsNewCardHost(whatsNew: WhatsNew?, kidLock: KidLock, onAll: () -> Unit) {
    val card by (whatsNew?.card ?: return).collectAsStateWithLifecycle()
    val locked by kidLock.locked.collectAsStateWithLifecycle()
    if (locked) return
    card?.let {
        WhatsNewCard(it, onDismiss = whatsNew::dismiss) {
            whatsNew.dismiss()
            onAll()
        }
    }
}

@Composable
fun WhatsNewCard(card: WhatsNewCard, onDismiss: () -> Unit, onAll: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        modifier = Modifier.testTag(WHATS_NEW_CARD_TAG),
        title = { Text(stringResource(R.string.whats_new_title, card.version)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                card.news.told.forEach { ChangeRow(it) }
                Quietly(R.plurals.whats_new_more, card.news.more)
                Quietly(R.plurals.whats_new_unnoticed, card.news.unnoticed)
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.whats_new_dismiss)) }
        },
        dismissButton = {
            TextButton(onClick = onAll, modifier = Modifier.testTag(WHATS_NEW_ALL_TAG)) {
                Text(stringResource(R.string.whats_new_all))
            }
        },
    )
}

@Composable
private fun Quietly(words: Int, count: Int) {
    if (count == 0) return
    Text(
        pluralStringResource(words, count, count),
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(top = 8.dp),
    )
}
