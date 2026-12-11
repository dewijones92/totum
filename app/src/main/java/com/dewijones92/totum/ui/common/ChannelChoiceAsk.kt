package com.dewijones92.totum.ui.common

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import com.dewijones92.totum.R
import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.domain.MediaSource
import com.dewijones92.totum.domain.titleOf
import com.dewijones92.totum.domain.youTubeChannelId

const val CHANNEL_CHOICE_TAG = "channel-choice"
const val CHANNEL_CHOICE_ROW_TAG = "channel-choice-row"

@Composable
internal fun ChannelChoiceAsk(chooser: ChannelChooser, subscribedIds: Set<String>) {
    var asking by remember { mutableStateOf<ChannelChooser.Ask?>(null) }
    LaunchedEffect(chooser) {
        chooser.asks.collect { next ->
            asking?.dismiss()
            asking = next
        }
    }
    val ask = asking ?: return
    val title = LocalItemShield.current.titleOf(ask.item)
    val close = {
        asking = null
        ask.dismiss()
    }
    AlertDialog(
        onDismissRequest = {
            Diag.log("nav", "\"${ask.item.title}\": the which-channel question was dismissed")
            close()
        },
        modifier = Modifier.testTag(CHANNEL_CHOICE_TAG),
        title = {
            Text(
                stringResource(
                    if (ask.purpose == ChannelChooser.Purpose.GO) {
                        R.string.channel_choice_go_title
                    } else {
                        R.string.channel_choice_follow_title
                    },
                    title,
                ),
            )
        },
        text = {
            Column {
                ask.channels.forEach { channel ->
                    val subscribed = channel.youTubeChannelId in subscribedIds
                    TextButton(
                        onClick = {
                            asking = null
                            ask.pick(channel)
                        },
                        modifier = Modifier.fillMaxWidth().testTag(CHANNEL_CHOICE_ROW_TAG),
                    ) {
                        Text(channelRowText(ask.purpose, channel, subscribed), modifier = Modifier.fillMaxWidth())
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = { close() }) { Text(stringResource(R.string.cancel)) } },
    )
}

@Composable
internal fun channelRowText(purpose: ChannelChooser.Purpose, channel: MediaSource.VideoChannel, subscribed: Boolean) =
    stringResource(
        when (purpose) {
            ChannelChooser.Purpose.GO ->
                if (subscribed) R.string.channel_choice_go_subscribed else R.string.channel_choice_go_not_subscribed
            ChannelChooser.Purpose.FOLLOW ->
                if (subscribed) R.string.channel_choice_unsubscribe else R.string.channel_choice_subscribe
        },
        channel.title,
    )
