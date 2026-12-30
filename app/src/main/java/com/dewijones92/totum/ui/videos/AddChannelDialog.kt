package com.dewijones92.totum.ui.videos

import androidx.compose.runtime.Composable
import com.dewijones92.totum.R
import com.dewijones92.totum.ui.common.AddByAddressDialog
import com.dewijones92.totum.ui.common.Adding
import com.dewijones92.totum.ui.videos.VideosViewModel.Subscribing

@Composable
internal fun AddChannelDialog(
    subscribing: Subscribing,
    onSubscribe: (String) -> Unit,
    onDismiss: () -> Unit,
) = AddByAddressDialog(
    title = R.string.add_channel,
    label = R.string.channel_url_label,
    adding = when (subscribing) {
        Subscribing.Idle -> Adding.NotYet
        Subscribing.InProgress -> Adding.UnderWay
        Subscribing.Done -> Adding.Done
        is Subscribing.Error -> Adding.Failed(subscribing.messageRes())
    },
    onAdd = onSubscribe,
    onDismiss = onDismiss,
)

private fun Subscribing.Error.messageRes(): Int = when (this) {
    Subscribing.Error.InvalidUrl -> R.string.error_invalid_url
    Subscribing.Error.Network -> R.string.error_network
    Subscribing.Error.NotAChannel -> R.string.error_not_a_channel
    Subscribing.Error.AlreadySubscribed -> R.string.error_already_subscribed_channel
}
