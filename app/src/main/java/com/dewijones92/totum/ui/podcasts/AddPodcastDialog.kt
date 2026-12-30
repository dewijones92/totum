package com.dewijones92.totum.ui.podcasts

import androidx.compose.runtime.Composable
import com.dewijones92.totum.R
import com.dewijones92.totum.ui.common.AddByAddressDialog
import com.dewijones92.totum.ui.common.Adding
import com.dewijones92.totum.ui.podcasts.PodcastsViewModel.Subscribing

@Composable
internal fun AddPodcastDialog(
    subscribing: Subscribing,
    onSubscribe: (String) -> Unit,
    onDismiss: () -> Unit,
) = AddByAddressDialog(
    title = R.string.add_podcast,
    label = R.string.feed_url_label,
    adding = when (subscribing) {
        Subscribing.Idle -> Adding.NotYet
        Subscribing.InProgress -> Adding.UnderWay
        Subscribing.Done -> Adding.Done
        is Subscribing.Error -> Adding.Failed(subscribing.messageRes())
    },
    onAdd = onSubscribe,
    onDismiss = onDismiss,
)

internal fun Subscribing.Error.messageRes(): Int = when (this) {
    Subscribing.Error.InvalidUrl -> R.string.error_invalid_url
    Subscribing.Error.Network -> R.string.error_network
    Subscribing.Error.InvalidFeed -> R.string.error_invalid_feed
    Subscribing.Error.AlreadySubscribed -> R.string.error_already_subscribed
}
