package com.dewijones92.totum.queue

import com.dewijones92.totum.data.queue.QueueGroup
import com.dewijones92.totum.domain.ChosenWay
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.PlayReason
import com.dewijones92.totum.domain.PlayableItem

class RunFromRow(
    val items: List<PlayableItem>,
    val from: MediaItemId?,
    val group: QueueGroup,
    val nowKeepsTheListAbove: Boolean = true,
    val reason: PlayReason = PlayReason.Chosen(ChosenWay.TAP),
) {
    val fromThereOn: List<PlayableItem> =
        if (from == null) items else items.dropWhile { it.item.id != from }.ifEmpty { items }
}
