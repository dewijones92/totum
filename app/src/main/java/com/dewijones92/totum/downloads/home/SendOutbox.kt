package com.dewijones92.totum.downloads.home

import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.data.backup.titleOf
import com.dewijones92.totum.data.home.OutboxEntry
import com.dewijones92.totum.data.home.QueuedJob
import com.dewijones92.totum.data.home.QueuedPhoneSend
import com.dewijones92.totum.data.home.QueuedShare
import com.dewijones92.totum.domain.ItemShields
import com.dewijones92.totum.operations.OperationEnd
import com.dewijones92.totum.operations.OperationKind
import com.dewijones92.totum.operations.Operations
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.IOException

internal class SendOutbox(
    private val memory: HomeMemory,
    private val operations: Operations,
    private val scope: CoroutineScope,
    private val label: (String) -> String,
) {
    private val lock = Mutex()
    private val held = MutableStateFlow<List<OutboxEntry>>(emptyList())
    val entries: StateFlow<List<OutboxEntry>> = held.asStateFlow()
    private var loaded = false

    fun words(): String {
        val waiting = entries.value
        if (waiting.isEmpty()) return "empty"
        return "${waiting.size} waiting: " + waiting.joinToString(" | ") { "${it.key} queued ${it.queuedAtEpochMs}" }
    }

    suspend fun restore() = lock.withLock { loadLocked() }

    suspend fun add(entry: OutboxEntry, why: String): Boolean = lock.withLock {
        loadLocked()
        val before = held.value
        val existing = before.indexOfFirst { it.key == entry.key }
        held.value = if (existing >= 0) before.toMutableList().also { it[existing] = entry } else before + entry
        saveLocked()
        Diag.log(
            TAG,
            "dewidebug outbox: ${if (existing >= 0) "replaced" else "held"} \"${entry.title}\" [key=${entry.key} " +
                "kind=${kindOf(entry)}] because $why; ${held.value.size} waiting now",
        )
        if (existing < 0) strip(entry)
        existing < 0
    }

    suspend fun remove(key: String, why: String): Boolean = lock.withLock {
        loadLocked()
        val gone = held.value.firstOrNull { it.key == key } ?: return@withLock false
        held.value = held.value.filterNot { it.key == key }
        saveLocked()
        Diag.log(TAG, "dewidebug outbox: dropped \"${gone.title}\" [key=$key] because $why; ${held.value.size} left")
        true
    }

    private suspend fun loadLocked() {
        if (loaded) return
        loaded = true
        val saved = withContext(memory.io) { memory.outbox.load() }
        held.value = saved
        Diag.log(
            TAG,
            "dewidebug outbox: ${saved.size} send-home request(s) restored from disk, each sent when home answers",
        )
        saved.forEach { strip(it) }
    }

    private suspend fun saveLocked() {
        val now = held.value
        try {
            withContext(memory.io) { memory.outbox.save(now) }
        } catch (failure: IOException) {
            Diag.warn(
                TAG,
                "dewidebug outbox: could not be saved (${failure.javaClass.simpleName}); " +
                    "${now.size} held in memory only",
            )
        }
    }

    private fun strip(entry: OutboxEntry) = scope.launch {
        try {
            operations.track("outbox:${entry.key}", OperationKind.TASK, label(subjectOf(entry))) {
                held.map { list -> list.any { it.key == entry.key } }.first { present -> !present }
                OperationEnd.Done(1)
            }
        } catch (cancelled: CancellationException) {
            if (cancelled.message == Operations.CANCELLED_FROM_STRIP) {
                remove(entry.key, "it was withdrawn from the progress strip")
            }
            throw cancelled
        }
    }

    private fun subjectOf(entry: OutboxEntry): String = when (entry) {
        is QueuedJob -> ItemShields.titleOf(entry.request.item)
        is QueuedShare -> entry.title
        is QueuedPhoneSend -> entry.title
    }

    private fun kindOf(entry: OutboxEntry): String = when (entry) {
        is QueuedJob -> "job"
        is QueuedShare -> "shared link"
        is QueuedPhoneSend -> "send to another phone"
    }
}
