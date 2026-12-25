package com.dewijones92.totum.queue

import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.data.queue.QueueSnapshot
import com.dewijones92.totum.data.queue.QueueStore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay

internal class QueueSaver(
    private val store: QueueStore,
    private val loadGuard: QueueLoadGuard,
    private val announce: (QueueNotice) -> Unit,
) {
    private val requests = Channel<QueueSnapshot>(Channel.CONFLATED)

    fun ask(snapshot: QueueSnapshot) {
        requests.trySend(snapshot)
    }

    suspend fun saveAsAsked() {
        for (snapshot in requests) {
            if (loadGuard.canPersist) {
                saveUntilWritten(snapshot)
            } else {
                Diag.warn(
                    "queue",
                    "dewidebug refused to save queue snapshot of ${snapshot.entries.size} entry/entries " +
                        "(cursor=${snapshot.currentIndex}): ${loadGuard.saveBlockReason}",
                )
            }
        }
    }

    private suspend fun saveUntilWritten(asked: QueueSnapshot) {
        var newest = asked
        var failures = 0
        while (true) {
            val failure = failureOfSaving(newest) ?: break
            val waitMs = WAITS_MS.getOrElse(failures) { WAITS_MS.last() }
            failures++
            Diag.warn(
                "queue",
                "dewidebug the queue could not be saved (failure $failures in a row, " +
                    "${newest.entries.size} entries, cursor ${newest.currentIndex}); " +
                    "trying again in ${waitMs}ms with the queue as it is then",
                failure,
            )
            if (failures == 1) {
                val detail = failure.message?.takeIf { it.isNotBlank() } ?: failure.javaClass.simpleName
                announce(QueueNotice.SavePaused(QueueSavePausedReason.SaveFailed(detail)))
            }
            delay(waitMs)
            newest = requests.tryReceive().getOrNull() ?: newest
        }
        if (failures > 0) {
            Diag.log(
                "queue",
                "dewidebug the queue was saved after $failures failed save(s): ${newest.entries.size} entries, " +
                    "cursor ${newest.currentIndex}",
            )
        }
    }

    @Suppress("TooGenericExceptionCaught")
    private suspend fun failureOfSaving(snapshot: QueueSnapshot): Exception? =
        try {
            store.save(snapshot)
            null
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            failure
        }

    internal companion object {
        val WAITS_MS = listOf(1_000L, 5_000L, 15_000L, 60_000L)
    }
}
