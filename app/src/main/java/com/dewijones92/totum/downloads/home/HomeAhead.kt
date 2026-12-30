package com.dewijones92.totum.downloads.home

import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.common.IdValueFile
import com.dewijones92.totum.data.queue.QueueEntry
import com.dewijones92.totum.data.queue.QueueSnapshot
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.PlayableItem
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.File

fun aheadFor(
    snapshot: QueueSnapshot,
    keep: Map<String, Int>,
    present: (MediaItemId) -> Boolean,
    finished: (PlayableItem) -> Boolean,
    groupOf: (QueueEntry) -> String? = { it.group?.id },
): List<PlayableItem> = keep.flatMap { (groupId, count) ->
    val members = snapshot.entries.withIndex().filter { groupOf(it.value) == groupId }
    val place = snapshot.place
    val playingHere = snapshot.entries.getOrNull(place)?.let(groupOf) == groupId
    val from = if (playingHere) place + 1 else 0
    members.asSequence()
        .filter { it.index >= from }
        .map { it.value.item }
        .filter { !finished(it) }
        .take(count)
        .filter { !present(it.item.id) }
        .toList()
}

class HomeAhead(
    private val file: File?,
    private val scope: CoroutineScope,
    private val io: kotlinx.coroutines.CoroutineDispatcher = Dispatchers.IO,
    private val now: () -> Long = System::currentTimeMillis,
) {
    private val kept = IdValueFile(file, "home-ahead choices", TAG, valueOf = String::toIntOrNull)
    private val mutableKeep = MutableStateFlow(kept.load())
    val keep: StateFlow<Map<String, Int>> = mutableKeep.asStateFlow()
    private val asked = mutableMapOf<MediaItemId, Long>()
    private val beenHome = mutableSetOf<MediaItemId>()
    private var saidWaiting = false

    fun choose(groupId: String, count: Int?, why: String) {
        Diag.log(TAG, "group $groupId keeps ${count ?: "nothing"} ahead at home ($why)")
        mutableKeep.update { if (count == null) it - groupId else it + (groupId to count) }
        save()
    }

    fun start(
        queue: StateFlow<QueueSnapshot>,
        present: Flow<Set<MediaItemId>?>,
        finished: (PlayableItem) -> Boolean,
        send: (PlayableItem) -> Unit,
    ) {
        scope.launch {
            combine(queue, keep, present) { snapshot, keep, there -> Triple(snapshot, keep, there) }
                .collect { (snapshot, keep, known) ->
                    if (keep.isEmpty()) return@collect
                    val there = known ?: return@collect waiting()
                    beenHome += there
                    val wanted = aheadFor(snapshot, keep, { it in beenHome || recentlyAsked(it) }, finished)
                    if (wanted.isNotEmpty()) {
                        Diag.log(
                            TAG,
                            "sending ${wanted.size} home ahead: ${wanted.joinToString { "\"${it.item.title}\"" }}"
                        )
                    }
                    wanted.forEach {
                        asked[it.item.id] = now()
                        send(it)
                    }
                }
        }
    }

    private fun recentlyAsked(id: MediaItemId): Boolean = asked[id]?.let { now() - it < RETRY_MS } == true

    private fun waiting() {
        if (saidWaiting) return
        saidWaiting = true
        Diag.log(TAG, "keeping groups ahead at home waits for home's list of downloads")
    }

    private fun save() {
        if (file != null) scope.launch(io) { kept.save { mutableKeep.value } }
    }

    private companion object {
        const val TAG = "home"
        const val RETRY_MS = 30 * 60_000L
    }
}
