package com.dewijones92.totum.data.history

import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.data.download.DownloadManager
import com.dewijones92.totum.data.queue.QueueSnapshot
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.PlayableItem
import com.dewijones92.totum.domain.fillingSilenceFrom
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.first

/**
 * What the phone already knows about an item id: the one seam that answers it. A source that does not know the
 * id answers null; [inOrder] combines several, the first to know a fact winning.
 */
public fun interface KnownItems {
    public suspend fun find(id: MediaItemId): PlayableItem?

    public companion object {
        public val NONE: KnownItems = KnownItems { null }

        public fun inOrder(vararg sources: KnownItems): KnownItems = KnownItems { id ->
            sources.fold<KnownItems, PlayableItem?>(null) { known, source ->
                val found = source.find(id)
                if (known == null) found else found?.let { known.fillingSilenceFrom(it) } ?: known
            }
        }

        public fun inQueue(snapshot: () -> QueueSnapshot): KnownItems = KnownItems { id ->
            snapshot().entries.firstOrNull { it.item.item.id == id }?.item
        }

        public fun downloaded(manager: DownloadManager): KnownItems = KnownItems { id ->
            manager.observeDownloaded().first().firstOrNull { it.playable.item.id == id }?.playable
        }

        public fun inHistory(store: PlayHistoryStore): KnownItems = KnownItems { id ->
            store.observe().first().firstOrNull { it.item.id == id }
        }
    }
}

/**
 * The item as History should hold it for a play another device reported ([fromTarget], the Pi's own, often poorer,
 * copy): when the phone already knows the item, its facts stand and only gaps are filled from the target's copy, so
 * a known title, thumbnail, author or duration is never blanked; an item the phone does not know is recorded as the
 * target sent it. A source that fails is logged and treated as not knowing.
 */
@Suppress("TooGenericExceptionCaught")
public suspend fun KnownItems.recordedAs(fromTarget: PlayableItem, on: PlayedOn): PlayableItem {
    val id = fromTarget.item.id
    val phone = try {
        find(id)
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Diag.warn(
            "history",
            "dewidebug history: ${id.value} from ${on.label}: could not look up what the phone knows " +
                "(${e::class.simpleName}: ${e.message}); recorded as the target sent it",
        )
        null
    }
    if (phone == null) {
        Diag.log(
            "history",
            "dewidebug history: ${id.value} from ${on.label}: the phone does not know this item; recorded as the " +
                "target sent it [title=\"${fromTarget.item.title}\" thumbnail=${fromTarget.item.thumbnailUrl != null}]",
        )
        return fromTarget
    }
    val recorded = phone.fillingSilenceFrom(fromTarget)
    Diag.log(
        "history",
        "dewidebug history: ${id.value} from ${on.label}: the phone knows this item; recorded with the phone's " +
            "facts [title=\"${recorded.item.title}\" thumbnail=${recorded.item.thumbnailUrl != null} " +
            "gapsFilledFromTarget=${recorded != phone} targetCopyWasPoorer=${recorded != fromTarget}]",
    )
    return recorded
}
