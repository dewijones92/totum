package com.dewijones92.totum.ui.queue

import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import com.dewijones92.totum.data.queue.QueueEntry
import com.dewijones92.totum.data.queue.QueueSnapshot
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.PlayableItem
import com.dewijones92.totum.queue.EditableQueue
import com.dewijones92.totum.queue.GroupDownload

internal class QueueSurface(
    val queue: EditableQueue,
    val snapshot: QueueSnapshot,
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
) {
    val plays: Boolean get() = snapshot.currentIndex in snapshot.entries.indices
}

internal data class TimeLeftRule(val speed: Float = 1f, val counts: (PlayableItem) -> Boolean = { true })

internal data class PhoneQueueTools(
    val offline: Boolean,
    /** Null for a group with nothing in it to download. */
    val downloading: (String) -> GroupDownload?,
    val onSetDownload: (String, Boolean) -> Unit,
    val onPullNew: suspend (String) -> String,
    val homeAheadOf: (String) -> Int?,
    val onKeepAtHome: ((String, Int?) -> Unit)?,
    val liveRadioGroup: String?,
    val onTune: (() -> Unit)?,
    val onShuffled: (List<QueueEntry>, String, Boolean) -> Unit,
)
