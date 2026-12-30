package com.dewijones92.totum.ui.inbox

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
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
import com.dewijones92.totum.data.home.PiReach
import com.dewijones92.totum.data.inbox.InboxPhone
import com.dewijones92.totum.di.AppContainer
import com.dewijones92.totum.inbox.PhoneInboxHub
import com.dewijones92.totum.jobs.agoText
import com.dewijones92.totum.ui.common.LocalNow
import kotlinx.coroutines.launch

const val SEND_TO_PHONE_DIALOG_TAG = "send-to-phone-dialog"

@Composable
internal fun PhoneSendAsk(container: AppContainer) {
    val hub = container.phoneInbox ?: return
    var asking by remember { mutableStateOf<PhoneInboxHub.Ask?>(null) }
    LaunchedEffect(hub) { hub.asks.collect { asking = it } }
    val ask = asking ?: return
    val phones by hub.sync.phones.collectAsStateWithLifecycle()
    var read by remember(ask) { mutableStateOf(false) }
    var reach by remember(ask) { mutableStateOf(PiReach.REACHED) }
    LaunchedEffect(ask) {
        reach = hub.sync.poll("the send-to-phone picker opened").reach
        Diag.log("inbox", "dewidebug the send-to-phone picker shows its list for reach=$reach")
        read = true
    }
    val scope = container.applicationScope
    val context = LocalContext.current
    val resources = LocalResources.current
    val now = LocalNow.current.toEpochMilli()
    AlertDialog(
        onDismissRequest = { asking = null },
        modifier = Modifier.testTag(SEND_TO_PHONE_DIALOG_TAG),
        title = { Text(stringResource(R.string.send_picker_title, ask.title)) },
        text = {
            Column {
                if (ask.cutShort) {
                    Text(
                        stringResource(R.string.send_only_first, ask.going, ask.items.size),
                        Modifier.padding(bottom = 8.dp),
                    )
                }
                when {
                    !read -> Text(stringResource(R.string.send_picker_loading))
                    reach == PiReach.TOO_OLD -> Text(stringResource(R.string.send_picker_needs_updating))
                    reach != PiReach.REACHED -> Text(stringResource(R.string.send_picker_unreachable))
                    phones.isEmpty() -> Text(stringResource(R.string.send_picker_none))
                    else -> phones.forEach { phone ->
                        PhoneChoice(phone, context.agoText(phone.lastSeenMs, now)) {
                            asking = null
                            Diag.log("inbox", "dewidebug picked ${phone.label} (${phone.id}) for \"${ask.title}\"")
                            scope.launch {
                                hub.send(
                                    ask,
                                    phone,
                                    label = { resources.getString(R.string.send_strip, it) },
                                    said = PhoneInboxHub.SendWords(
                                        done = { resources.getString(R.string.send_done, it) },
                                        held = { resources.getString(R.string.send_held, it) },
                                        refused = { who, why -> resources.getString(R.string.send_refused, who, why) },
                                        onlyFirst = { going, asked ->
                                            resources.getString(R.string.send_only_first, going, asked)
                                        },
                                    ),
                                )
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = { asking = null }) { Text(stringResource(R.string.send_cancel)) } },
    )
}

@Composable
private fun PhoneChoice(phone: InboxPhone, seen: String, onPick: () -> Unit) {
    TextButton(onClick = onPick, modifier = Modifier.fillMaxWidth().testTag("send-to-${phone.id}")) {
        Text(stringResource(R.string.send_picker_phone_seen, phone.label, seen))
    }
}
