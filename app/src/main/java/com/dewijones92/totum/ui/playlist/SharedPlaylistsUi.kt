package com.dewijones92.totum.ui.playlist

import android.content.res.Resources
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.dewijones92.totum.R
import com.dewijones92.totum.data.playlist.shared.DeletedPlaylist
import com.dewijones92.totum.data.playlist.shared.SharingSign
import com.dewijones92.totum.jobs.agoText
import com.dewijones92.totum.playlists.SharedPlaylists
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

const val SHARING_SIGN_TAG = "playlists-sharing-sign"

private const val READS_THE_CLOCK_EVERY_MS = 30_000L

@Composable
internal fun rememberNowMs(): Long {
    val now by produceState(System.currentTimeMillis()) {
        while (true) {
            delay(READS_THE_CLOCK_EVERY_MS)
            value = System.currentTimeMillis()
        }
    }
    return now
}

/** The one line that says whether these are the playlists of every device, and else why not. */
@Composable
internal fun SharingSignLine(shared: SharedPlaylists, outlivesThePage: CoroutineScope, modifier: Modifier = Modifier) {
    val sign by shared.sharing.sign.collectAsStateWithLifecycle(null)
    val joined by shared.sharing.joinedToTell.collectAsStateWithLifecycle(0)
    val now = rememberNowMs()
    LaunchedEffect(shared) { shared.syncSoon("the playlists page was opened") }
    DisposableEffect(joined) {
        val told = joined
        onDispose { if (told > 0) outlivesThePage.launch { shared.sharing.toldJoined() } }
    }
    val context = LocalContext.current
    Column(modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp)) {
        sign?.words(LocalResources.current) { context.agoText(it, now) }?.let { words ->
            Text(
                text = words,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.testTag(SHARING_SIGN_TAG),
            )
        }
        if (joined > 0) {
            Text(
                text = pluralStringResource(R.plurals.share_joined, joined, joined),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.padding(top = 4.dp),
            )
        }
    }
}

/** Null for somebody without a home server: there is nothing to share through, and the page is as it always was. */
internal fun SharingSign.words(resources: Resources, ago: (Long) -> String): String? = when (this) {
    SharingSign.NoHomeServer -> null
    SharingSign.Off -> resources.getString(R.string.share_off)
    SharingSign.NotSignedIn -> resources.getString(R.string.share_not_signed_in)
    SharingSign.NoCopy -> resources.getString(R.string.share_no_copy)
    is SharingSign.Asking -> resources.getString(if (joining) R.string.share_joining else R.string.share_asking)
    is SharingSign.Same -> resources.getString(R.string.share_same, ago(atMs))
    is SharingSign.NotNow -> listOfNotNull(
        heardAtMs.let { heard ->
            when {
                piTooOld -> resources.getString(R.string.share_pi_too_old)
                heard == null -> resources.getString(R.string.share_not_reached)
                else -> resources.getString(R.string.share_not_reached_since, ago(heard))
            }
        },
        waiting.takeIf { it > 0 }?.let { resources.getQuantityString(R.plurals.share_waiting, it, it) },
    ).joinToString(" · ")
}

/** At the end of the list: what was deleted on any device in the last 30 days, closed until it is asked for. */
internal fun LazyListScope.recentlyDeleted(
    deleted: List<DeletedPlaylist>,
    open: Boolean,
    onOpen: (Boolean) -> Unit,
    onBringBack: (DeletedPlaylist) -> Unit,
) {
    if (deleted.isEmpty()) return
    item(key = "recently-deleted") {
        Column(
            Modifier.fillMaxWidth().clickable { onOpen(!open) }.padding(horizontal = 16.dp, vertical = 12.dp),
        ) {
            Text(
                text = stringResource(R.string.recently_deleted, deleted.size),
                style = MaterialTheme.typography.titleSmall,
            )
            if (open) {
                Text(
                    text = stringResource(R.string.recently_deleted_intro),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
    if (open) items(deleted, key = { "deleted ${it.id}" }) { gone -> DeletedRow(gone) { onBringBack(gone) } }
}

@Composable
private fun DeletedRow(gone: DeletedPlaylist, onBringBack: () -> Unit) {
    val ago = LocalContext.current.agoText(gone.deletedAtMs, rememberNowMs())
    val by = gone.by
    val told = if (by == null) {
        stringResource(R.string.recently_deleted_when, ago)
    } else {
        stringResource(R.string.recently_deleted_on, by, ago)
    }
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp, top = 4.dp, bottom = 4.dp),
    ) {
        Column(Modifier.weight(1f)) {
            Text(text = gone.name, style = MaterialTheme.typography.bodyLarge)
            Text(
                text = pluralStringResource(R.plurals.playlist_item_count, gone.items, gone.items) + " · " + told,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        TextButton(onClick = onBringBack) { Text(stringResource(R.string.bring_back)) }
    }
}
