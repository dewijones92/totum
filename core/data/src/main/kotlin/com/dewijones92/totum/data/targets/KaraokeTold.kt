package com.dewijones92.totum.data.targets

import com.dewijones92.totum.data.backup.BackupItem
import com.dewijones92.totum.data.queue.QueueEdit
import com.dewijones92.totum.domain.KaraokeIds
import com.dewijones92.totum.domain.MediaItemId
import kotlinx.serialization.Serializable

/** The owner's karaoke page, told to the Pi with a song. The Pi holds it in memory only and tells nobody (ADR 330). */
@Serializable
public data class KaraokePageAsk(val address: String, val singer: Boolean = true) {
    override fun toString(): String = "a karaoke page, singer=$singer"
}

public val BackupItem.isKaraoke: Boolean get() = KaraokeIds.isOne(itemId)

/** As the Pi is told of it: a karaoke song by its id, without the name, who made it or any address (ADR 330). */
public fun BackupItem.asTold(): BackupItem = if (!isKaraoke) {
    this
} else {
    copy(
        title = KaraokeIds.UNNAMED,
        author = null,
        publisher = null,
        thumbnailUrl = KaraokeIds.parse(MediaItemId(itemId))?.let { KaraokeIds.picture(it).value },
        mediaUrl = null,
        sourceUrl = null,
        albumId = null,
        albumTitle = null,
    )
}

public fun TargetQueueRequest.asTold(page: KaraokePageAsk?): TargetQueueRequest {
    if (items.none { it.isKaraoke }) return this
    return copy(items = items.map { it.asTold() }, sleep = sleep?.asTold(), karaoke = page)
}

/** [page] goes along while the device holds a karaoke song: a Pi that started again has forgotten it. */
public fun TargetControl.asTold(page: KaraokePageAsk?): TargetControl {
    val back = edit as? QueueEdit.PutBack
    return copy(sleep = sleep?.asTold(), edit = back?.copy(item = back.item.asTold()) ?: edit, karaoke = page)
}

/** The timer's title is that of what it waits for, which can be a song. */
private fun TargetSleepAsk.asTold(): TargetSleepAsk =
    if (title != null && itemIds.any(KaraokeIds::isOne)) copy(title = KaraokeIds.UNNAMED) else this
