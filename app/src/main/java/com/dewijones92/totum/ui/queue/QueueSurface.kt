package com.dewijones92.totum.ui.queue

import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import com.dewijones92.totum.data.queue.QueueEntry
import com.dewijones92.totum.data.queue.QueueSnapshot
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.PlayableItem
import com.dewijones92.totum.queue.EditableQueue

internal class QueueSurface(
    val queue: EditableQueue,
    val snapshot: QueueSnapshot,
    /** It makes a sound now. */
    val isPlaying: State<Boolean>,
    val progress: State<Float?>,
    val onPlay: (Int, MediaItemId) -> Unit,
    val empty: @Composable () -> Unit,
    val jumpsOnOpen: Boolean = true,
    val startingId: MediaItemId? = null,
    val timeLeft: TimeLeftRule = TimeLeftRule(),
    val top: (@Composable () -> Unit)? = null,
    val rowNotes: @Composable (MediaItemId) -> List<String> = { emptyList() },
    val onPlayNext: ((QueueEntry) -> Unit)? = null,
    val phone: PhoneQueueTools? = null,
    /** False while a device has not said yet what is in its queue: then no rows does not mean an empty queue. */
    val known: Boolean = true,
    /** It plays, or loads to play: what is not is paused. */
    val underWay: State<Boolean> = isPlaying,
    val onlyThere: Set<MediaItemId> = emptySet(),
    val activeItemId: MediaItemId? = null,
) {
    val plays: Boolean get() = snapshot.currentIndex in snapshot.entries.indices

    val jumpTargetIndex: Int
        get() = snapshot.currentIndex.takeIf { it in snapshot.entries.indices }
            ?: activeItemId?.let { id -> snapshot.entries.indexOfFirst { it.item.item.id == id } }
                ?.takeIf { it in snapshot.entries.indices }
            ?: snapshot.place.takeIf { it in snapshot.entries.indices }
            ?: QueueSnapshot.NOTHING_PLAYING

    val canJumpToCurrent: Boolean get() = jumpTargetIndex in snapshot.entries.indices
}

internal data class TimeLeftRule(val speed: Float = 1f, val counts: (PlayableItem) -> Boolean = { true })

internal data class PhoneQueueTools(
    val offline: Boolean,
    val downloading: (String) -> Boolean,
    val onSetDownload: (String, Boolean) -> Unit,
    val onPullNew: suspend (String) -> String,
    val homeAheadOf: (String) -> Int?,
    val onKeepAtHome: ((String, Int?) -> Unit)?,
    val liveRadioGroup: String?,
    val onTune: (() -> Unit)?,
    val onShuffled: (List<QueueEntry>, String, Boolean) -> Unit,
)
