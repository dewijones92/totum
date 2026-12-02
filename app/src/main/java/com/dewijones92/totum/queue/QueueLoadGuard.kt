package com.dewijones92.totum.queue

import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.data.queue.QueueSnapshot
import com.dewijones92.totum.operations.OperationEnd
import com.dewijones92.totum.operations.OperationKind
import com.dewijones92.totum.operations.Operations
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

internal class QueueLoadGuard(
    private val scope: CoroutineScope,
    private val loadWaitMs: Long,
    private val clock: () -> Long,
    private val operations: Operations?,
    private val loadingLabel: String,
    private val announce: (QueueNotice) -> Unit,
) {
    private sealed interface Phase {
        data object Loading : Phase
        data object Loaded : Phase
        data class Failed(val detail: String) : Phase
        data class TimedOut(val waitedMs: Long) : Phase
    }

    private data class PendingAction(
        val why: String,
        val arrivedAtMs: Long,
        val run: () -> Unit,
    )

    private val lock = Any()
    private var phase: Phase = Phase.Loading
    private var diverged = false
    private var noticeSent = false
    private var pending: MutableList<PendingAction>? = mutableListOf()
    private var watcherStarted = false
    private val settled = CompletableDeferred<Unit>()

    private val _hydrated = MutableStateFlow(false)
    val hydrated: StateFlow<Boolean> = _hydrated.asStateFlow()

    val isLoading: Boolean
        get() = synchronized(lock) { pending != null }

    val canPersist: Boolean
        get() = synchronized(lock) { phase == Phase.Loaded && !diverged }

    val saveBlockReason: String
        get() = synchronized(lock) {
            when (val current = phase) {
                Phase.Loading -> "saved queue is still loading"
                is Phase.Failed -> "saved queue failed to load (${current.detail})"
                is Phase.TimedOut -> "saved queue timed out after ${current.waitedMs}ms"
                Phase.Loaded -> if (diverged) "in-memory queue diverged before load" else "ok"
            }
        }

    @Suppress("TooGenericExceptionCaught")
    fun startLoad(load: suspend () -> QueueSnapshot, applyLoaded: (QueueSnapshot) -> Unit) {
        scope.launch(start = CoroutineStart.UNDISPATCHED) {
            try {
                val saved = load()
                onLoadSucceeded(saved, applyLoaded)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                onLoadFailed(failure)
            }
        }
    }

    fun deferIfLoading(why: String, action: () -> Unit): Boolean {
        val launchWatcher: Boolean
        synchronized(lock) {
            val list = pending ?: return false
            list += PendingAction(why, clock(), action)
            launchWatcher = !watcherStarted
            watcherStarted = true
        }
        if (launchWatcher) {
            scope.launch { waitForSettle(why) }
        }
        return true
    }

    suspend fun awaitLoad(why: String) {
        if (settled.isCompleted) return
        val startedAt = clock()
        waitForSettle(why)
        val waited = (clock() - startedAt).coerceAtLeast(0L)
        Diag.log(
            "queue",
            "dewidebug waited ${waited}ms for the queue to load before applying $why [${outcomeLabel()}]",
        )
    }

    private suspend fun waitForSettle(why: String) {
        if (settled.isCompleted) return
        val startedAt = clock()
        val arrived = awaitBounded()
        if (!arrived) {
            onTimedOut(why, (clock() - startedAt).coerceAtLeast(0L))
        }
    }

    private suspend fun awaitBounded(): Boolean {
        val ops = operations
        if (ops == null || ops.isRunning(OP_KEY)) {
            return withTimeoutOrNull(loadWaitMs) { settled.await() } != null
        }
        var arrived = false
        ops.track(OP_KEY, OperationKind.TASK, loadingLabel) {
            arrived = withTimeoutOrNull(loadWaitMs) { settled.await() } != null
            if (arrived && canPersist) {
                OperationEnd.Done(1)
            } else {
                OperationEnd.Failed(saveBlockReason)
            }
        }
        return arrived
    }

    private fun onLoadSucceeded(saved: QueueSnapshot, applyLoaded: (QueueSnapshot) -> Unit) {
        val toDrain: List<PendingAction>
        val alreadyDiverged: Boolean
        synchronized(lock) {
            alreadyDiverged = diverged
            if (!alreadyDiverged) {
                applyLoaded(saved)
                phase = Phase.Loaded
                toDrain = pending.orEmpty()
                pending = null
            } else {
                toDrain = emptyList()
            }
        }
        if (alreadyDiverged) {
            Diag.warn(
                "queue",
                "dewidebug saved queue loaded late (${saved.entries.size} entries, cursor ${saved.currentIndex}) " +
                    "after in-memory changes had already run: keeping the stored queue untouched and not saving",
            )
            settled.complete(Unit)
            return
        }
        Diag.log(
            "queue",
            "hydrated ${saved.entries.size} entries, cursor ${saved.currentIndex}" +
                if (toDrain.isNotEmpty()) "; applying ${toDrain.size} waiting change(s)" else "",
        )
        _hydrated.value = true
        drain(toDrain, "loaded ${saved.entries.size} entries")
        settled.complete(Unit)
    }

    private fun onLoadFailed(failure: Exception) {
        val detail = failure.message?.takeIf { it.isNotBlank() } ?: failure.javaClass.simpleName
        val toDrain: List<PendingAction>
        val shouldAnnounce: Boolean
        synchronized(lock) {
            if (phase != Phase.Loading) return
            phase = Phase.Failed(detail)
            diverged = true
            toDrain = pending.orEmpty()
            pending = null
            shouldAnnounce = !noticeSent
            noticeSent = true
        }
        Diag.warn(
            "queue",
            "dewidebug saved queue failed to load ($detail): applying changes in memory only and refusing to save",
            failure,
        )
        if (shouldAnnounce) announce(QueueNotice.SavePaused(QueueSavePausedReason.LoadFailed(detail)))
        drain(toDrain, "load failed ($detail); in-memory only, not saving")
        settled.complete(Unit)
    }

    private fun onTimedOut(why: String, waitedMs: Long) {
        val toDrain: List<PendingAction>
        val shouldAnnounce: Boolean
        synchronized(lock) {
            if (phase != Phase.Loading) return
            phase = Phase.TimedOut(waitedMs)
            diverged = true
            toDrain = pending.orEmpty()
            pending = null
            shouldAnnounce = !noticeSent
            noticeSent = true
        }
        Diag.warn(
            "queue",
            "dewidebug saved queue did not load after ${waitedMs}ms while waiting for $why: " +
                "applying changes in memory only and refusing to save",
        )
        if (shouldAnnounce) announce(QueueNotice.SavePaused(QueueSavePausedReason.TimedOut(waitedMs)))
        drain(toDrain, "timed out after ${waitedMs}ms; in-memory only, not saving")
        settled.complete(Unit)
    }

    private fun drain(actions: List<PendingAction>, outcome: String) {
        actions.forEach { action ->
            val waited = (clock() - action.arrivedAtMs).coerceAtLeast(0L)
            Diag.log(
                "queue",
                "dewidebug waited ${waited}ms for the queue to load before applying ${action.why} [$outcome]",
            )
            action.run()
        }
    }

    private fun outcomeLabel(): String = synchronized(lock) {
        when (val current = phase) {
            Phase.Loaded -> if (diverged) "diverged before load; not saving" else "loaded"
            is Phase.Failed -> "load failed (${current.detail}); in-memory only, not saving"
            is Phase.TimedOut -> "timed out after ${current.waitedMs}ms; in-memory only, not saving"
            Phase.Loading -> "still loading"
        }
    }

    internal companion object {
        const val OP_KEY = "queue-load"
        const val DEFAULT_WAIT_MS = 10_000L
        const val DEFAULT_LOADING_LABEL = "Loading your queue"
    }
}
