package com.dewijones92.totum.ui.inbox

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.dewijones92.totum.R
import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.data.backup.toPlayable
import com.dewijones92.totum.data.home.PiReach
import com.dewijones92.totum.data.inbox.NewFromPhone
import com.dewijones92.totum.di.AppContainer
import com.dewijones92.totum.jobs.agoText
import com.dewijones92.totum.operations.showing
import com.dewijones92.totum.ui.common.BackHeader
import com.dewijones92.totum.ui.common.LocalNow
import com.dewijones92.totum.ui.common.MediaItemRow
import com.dewijones92.totum.ui.common.listActions
import com.dewijones92.totum.ui.common.rememberActionsInReach
import com.dewijones92.totum.ui.common.rowFacts
import kotlinx.coroutines.async

const val NEW_FROM_PHONES_LIST_TAG = "new-from-phones-list"
const val NEW_FROM_PHONES_EMPTY_TAG = "new-from-phones-empty"
const val NEW_FROM_PHONES_TOO_OLD_TAG = "new-from-phones-too-old"

internal enum class NewFromPhonesNotice { NONE, PI_TOO_OLD, NOTHING_NEW }

internal fun newFromPhonesNotice(reach: PiReach?, held: Int): NewFromPhonesNotice = when {
    reach == PiReach.TOO_OLD -> NewFromPhonesNotice.PI_TOO_OLD
    held == 0 -> NewFromPhonesNotice.NOTHING_NEW
    else -> NewFromPhonesNotice.NONE
}

@Composable
fun NewFromPhonesScreen(container: AppContainer, onBack: () -> Unit, modifier: Modifier = Modifier) {
    val hub = container.phoneInbox
    val resources = LocalResources.current
    var checks by remember { mutableIntStateOf(0) }
    LaunchedEffect(checks) {
        hub ?: return@LaunchedEffect
        Diag.log("inbox", "dewidebug the New page asked the Pi for anything sent (press $checks)")
        container.operations.showing("phone-inbox", resources.getString(R.string.inbox_strip)) {
            container.applicationScope.async { hub.sync.poll("the New page opened or was refreshed") }.await()
        }
    }
    val entries by (hub?.received?.entries ?: remember { kotlinx.coroutines.flow.MutableStateFlow(emptyList()) })
        .collectAsStateWithLifecycle()
    val reach by (hub?.sync?.reach ?: remember { kotlinx.coroutines.flow.MutableStateFlow<PiReach?>(null) })
        .collectAsStateWithLifecycle()
    LaunchedEffect(reach, entries.size) {
        Diag.log(
            "inbox",
            "dewidebug the New page shows ${newFromPhonesNotice(
                reach,
                entries.size
            )} [reach=$reach held=${entries.size}]",
        )
    }
    Surface(modifier = modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize()) {
            BackHeader(stringResource(R.string.inbox_title), onBack) {
                IconButton(onClick = { checks++ }, modifier = Modifier.testTag("new-from-phones-refresh")) {
                    Icon(Icons.Outlined.Refresh, contentDescription = stringResource(R.string.inbox_refresh))
                }
            }
            val listState = rememberLazyListState()
            val actionsInReach = rememberActionsInReach(listState)
            LazyColumn(Modifier.fillMaxSize().testTag(NEW_FROM_PHONES_LIST_TAG), listState) {
                item {
                    Text(
                        stringResource(R.string.inbox_intro),
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                    )
                }
                when (newFromPhonesNotice(reach, entries.size)) {
                    NewFromPhonesNotice.PI_TOO_OLD -> item {
                        Text(
                            stringResource(R.string.inbox_pi_too_old),
                            modifier = Modifier.padding(16.dp).testTag(NEW_FROM_PHONES_TOO_OLD_TAG),
                        )
                    }
                    NewFromPhonesNotice.NOTHING_NEW -> item {
                        Text(
                            stringResource(R.string.inbox_empty),
                            modifier = Modifier.padding(16.dp).testTag(NEW_FROM_PHONES_EMPTY_TAG),
                        )
                    }
                    NewFromPhonesNotice.NONE -> Unit
                }
                if (entries.isNotEmpty()) {
                    listActions(actionsInReach) {
                        TextButton(
                            onClick = { hub?.received?.dismissAll("the New page's Dismiss all") },
                            modifier = Modifier.padding(horizontal = 8.dp),
                        ) { Text(stringResource(R.string.inbox_dismiss_all)) }
                    }
                }
                items(entries, key = { it.key }) { NewRow(container, it) }
            }
        }
    }
}

@Composable
private fun NewRow(container: AppContainer, entry: NewFromPhone) {
    val playable = entry.item.toPlayable()
    val hub = container.phoneInbox
    val context = LocalContext.current
    val now = LocalNow.current.toEpochMilli()
    Column(Modifier.fillMaxWidth().testTag("new-from-phone-${entry.key}")) {
        if (playable == null) {
            Text(entry.item.title, Modifier.padding(horizontal = 16.dp, vertical = 8.dp))
        } else {
            MediaItemRow(
                item = playable.item,
                subtitleLines = listOf(
                    stringResource(R.string.inbox_from, entry.fromLabel, context.agoText(entry.sentAtMs, now)),
                ) + rowFacts(playable.item, playable.pillar),
                pillar = playable.pillar,
                onPlay = {
                    Diag.log("inbox", "dewidebug playing ${entry.key} from ${entry.fromLabel} from the New page")
                    container.playbackQueue.playAll(listOf(playable))
                    hub?.received?.dismiss(entry.key, "it was played")
                },
            )
        }
        Row(Modifier.padding(horizontal = 8.dp)) {
            if (playable != null) {
                TextButton(onClick = {
                    Diag.log("inbox", "dewidebug queueing ${entry.key} from ${entry.fromLabel} from the New page")
                    container.playbackQueue.enqueue(playable)
                    hub?.received?.dismiss(entry.key, "it was queued")
                }) { Text(stringResource(R.string.inbox_add)) }
            }
            TextButton(onClick = { hub?.received?.dismiss(entry.key, "dismissed by hand") }) {
                Text(stringResource(R.string.inbox_dismiss))
            }
        }
    }
}
