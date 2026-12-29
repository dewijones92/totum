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
    return copy(
        items = items.map { it.asTold() },
        groupTitle = groupTold(groupId, groupTitle),
        sleep = sleep?.asTold(),
        karaoke = page,
    )
}

/** [page] goes along while the device holds a karaoke song: a Pi that started again has forgotten it. */
public fun TargetControl.asTold(page: KaraokePageAsk?): TargetControl =
    copy(sleep = sleep?.asTold(), edit = edit?.asTold(), karaoke = page)

private fun QueueEdit.asTold(): QueueEdit = when {
    this is QueueEdit.PutBack && item.isKaraoke ->
        copy(item = item.asTold(), groupTitle = groupTold(groupId, groupTitle))
    this is QueueEdit.ShuffleTogether && ids.any(KaraokeIds::isOne) -> copy(title = GROUP)
    else -> this
}

/** The karaoke page's own group has the page's name in the app. Any other can have a song's name, or a person's. */
private fun groupTold(id: String?, title: String?): String? =
    if (title == null || id == KaraokeIds.SOURCE_NAME) title else GROUP

private const val GROUP = "🎤"

/** The timer's title is that of what it waits for, which can be a song. */
private fun TargetSleepAsk.asTold(): TargetSleepAsk =
    if (title != null && itemIds.any(KaraokeIds::isOne)) copy(title = KaraokeIds.UNNAMED) else this
