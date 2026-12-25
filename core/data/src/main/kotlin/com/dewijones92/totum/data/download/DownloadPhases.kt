package com.dewijones92.totum.data.download

import com.dewijones92.totum.domain.DownloadPhase
import com.dewijones92.totum.domain.DownloadState
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.isPaused
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

internal class DownloadPhases(private val clockMs: () -> Long) {

    private val phasesByItem = MutableStateFlow<Map<MediaItemId, DownloadPhase>>(emptyMap())

    private val plansByItem = MutableStateFlow<Map<MediaItemId, RetryPlan>>(emptyMap())

    private val waitingForSlot = LinkedHashMap<MediaItemId, Long>()

    val byItem: StateFlow<Map<MediaItemId, DownloadPhase>> = phasesByItem.asStateFlow()

    val plans: StateFlow<Map<MediaItemId, RetryPlan>> = plansByItem.asStateFlow()

    fun isPaused(id: MediaItemId): Boolean = phasesByItem.value[id]?.isPaused == true

    fun isHeldUp(id: MediaItemId): Boolean = isPaused(id) || phasesByItem.value[id] is DownloadPhase.WaitingForSlot

    fun set(id: MediaItemId, phase: DownloadPhase) = phasesByItem.update { it + (id to phase) }

    fun heardFrom(id: MediaItemId, state: DownloadState.Downloading) {
        if (state.phase == DownloadPhase.BehindThePlayer) {
            set(id, state.phase)
        } else if (state.downloadedBytes > 0 || phasesByItem.value[id] == DownloadPhase.BehindThePlayer) {
            clear(id)
        }
    }

    fun clear(id: MediaItemId) {
        if (id in phasesByItem.value) phasesByItem.update { it - id }
    }

    fun plan(id: MediaItemId, plan: RetryPlan) = plansByItem.update { it + (id to plan) }

    fun dropPlan(id: MediaItemId) {
        if (id in plansByItem.value) plansByItem.update { it - id }
    }

    fun enqueue(id: MediaItemId): Int = synchronized(waitingForSlot) {
        waitingForSlot[id] = clockMs()
        publishQueue()
        waitingForSlot.size - 1
    }

    fun dequeue(id: MediaItemId) = synchronized(waitingForSlot) {
        if (waitingForSlot.remove(id) != null) publishQueue()
    }

    private fun publishQueue() {
        val queue = waitingForSlot.entries.withIndex().associate { (index, entry) ->
            entry.key to DownloadPhase.WaitingForSlot(index, entry.value)
        }
        phasesByItem.update { current -> current.filterValues { it !is DownloadPhase.WaitingForSlot } + queue }
    }
}
