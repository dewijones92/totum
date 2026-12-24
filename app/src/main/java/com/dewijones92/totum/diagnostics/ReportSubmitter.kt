package com.dewijones92.totum.diagnostics

import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.operations.OperationEnd
import com.dewijones92.totum.operations.OperationKind
import com.dewijones92.totum.operations.Operations
import com.dewijones92.totum.operations.tracking
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.flow.updateAndGet
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

public sealed interface ReportFate {
    public data object Sent : ReportFate
    public data class WillRetry(
        val waiting: Int,
        val byItself: Boolean = true,
        val why: WaitReason? = null,
    ) : ReportFate
    public data class Refused(val setAside: Int) : ReportFate
    public data object NotWritten : ReportFate

    /** Nothing was left to send, which does not say what became of what was there before. */
    public data object NothingLeft : ReportFate
}

public fun UploadOutcome.fate(byItself: Boolean = true): ReportFate = when {
    refused > 0 -> ReportFate.Refused(refused)
    kept == 0 -> if (sent > 0) ReportFate.Sent else ReportFate.NothingLeft
    else -> ReportFate.WillRetry(kept, byItself, why)
}

public class ReportSubmitter(
    private val scope: CoroutineScope,
    private val send: (String, List<EncodedScreenshot>, (ReportFate) -> Unit) -> Unit,
    private val io: CoroutineDispatcher = Dispatchers.IO,
    private val operations: Operations? = null,
    private val subject: String = "",
    private val announce: (ReportFate) -> Unit = {},
    private val howFar: Flow<String?> = emptyFlow(),
    private val stillWaiting: () -> ReportFate = { ReportFate.WillRetry(waiting = 1) },
) {
    private val saving = MutableStateFlow(0)
    private val lastFate = MutableStateFlow<ReportFate?>(null)
    private val handled = MutableStateFlow(0)

    public val inFlight: StateFlow<Int> = saving.asStateFlow()
    public val last: StateFlow<ReportFate?> = lastFate.asStateFlow()
    public val completed: StateFlow<Int> = handled.asStateFlow()

    public fun submit(note: String, screenshots: List<EncodedScreenshot>, from: String): Job = scope.launch {
        val running = saving.updateAndGet { it + 1 }
        Diag.log(
            TAG,
            "dewidebug report from $from: ${note.length} chars and ${screenshots.size} screenshot(s) " +
                "handed to the report path ($running in flight)",
        )
        try {
            val answer = CompletableDeferred<ReportFate>()
            val fate = handle(note, screenshots, from, answer)
            settled(fate, from)
            if (fate is ReportFate.WillRetry && !answer.isCompleted) tellLate(answer, from)
        } finally {
            saving.update { it - 1 }
        }
    }

    private fun settled(fate: ReportFate, from: String) {
        lastFate.value = fate
        handled.update { it + 1 }
        Diag.log(TAG, "dewidebug report from $from ended: $fate")
        runCatching { announce(fate) }.onFailure { Diag.warn(TAG, "report from $from could not be announced", it) }
    }

    /** The person was told it is still on its way; when it then lands in the same pass, that is said too. */
    private fun tellLate(answer: CompletableDeferred<ReportFate>, from: String) {
        scope.launch {
            val fate = withTimeoutOrNull(LATE_ANSWER_MS) { answer.await() }
            if (fate == null || fate is ReportFate.WillRetry) return@launch
            settled(fate, from)
        }
    }

    @Suppress("TooGenericExceptionCaught")
    private suspend fun handle(
        note: String,
        screenshots: List<EncodedScreenshot>,
        from: String,
        answer: CompletableDeferred<ReportFate>,
    ): ReportFate {
        var fate: ReportFate = ReportFate.NotWritten
        operations.tracking(OPERATION_KEY, OperationKind.TASK, subject) { progress ->
            fate = withContext(io) {
                val watch = launch { howFar.collect { progress?.detail(it) } }
                try {
                    awaitFate(note, screenshots, from, answer)
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (failure: Exception) {
                    Diag.warn(TAG, "report from $from could not be written", failure)
                    ReportFate.NotWritten
                } finally {
                    watch.cancel()
                }
            }
            when (val done = fate) {
                ReportFate.Sent -> OperationEnd.Done(1)
                ReportFate.NothingLeft -> OperationEnd.Done(0)
                is ReportFate.WillRetry -> OperationEnd.Failed("will retry (${done.waiting} waiting)")
                is ReportFate.Refused -> OperationEnd.Failed("refused by your Pi, set aside")
                ReportFate.NotWritten -> OperationEnd.Failed("not saved")
            }
        }
        return fate
    }

    private suspend fun awaitFate(
        note: String,
        screenshots: List<EncodedScreenshot>,
        from: String,
        answer: CompletableDeferred<ReportFate>,
    ): ReportFate {
        send(note, screenshots) { fate -> answer.complete(fate) }
        return withTimeoutOrNull(UPLOAD_WAIT_MS) { answer.await() } ?: stillWaiting().also { fate ->
            Diag.log(
                TAG,
                "dewidebug report from $from: not accepted within ${UPLOAD_WAIT_MS / MS_PER_S} s; " +
                    "it is still on the phone and still being sent ($fate)",
            )
        }
    }

    private companion object {
        const val TAG = "diagnostics"
        const val OPERATION_KEY = "send-report"
        const val UPLOAD_WAIT_MS = 90_000L
        const val LATE_ANSWER_MS = 15 * 60_000L
        const val MS_PER_S = 1_000L
    }
}
