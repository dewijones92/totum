package com.dewijones92.totum.operations

import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.data.ask.AskOutcome
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.job
import kotlinx.coroutines.launch
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong

enum class OperationKind(val toastsResult: Boolean = true) {
    SHUFFLE_ARTIST,
    SHUFFLE_SOURCES,
    DISCOVER,
    OPEN_PAGE(toastsResult = false),
    PREPARE_TORRENT,
    DOWNLOAD_BATCH,
    TASK(toastsResult = false),
    SUBSCRIPTIONS_EXPORT,
    ASK,
    HOME_DOWNLOAD,
    HOME_UPLOAD,
    SEND_TO_TARGET,
    WAKE_TARGET,
    SWITCH_OFF_TARGET,
    IMPORT_PHOTOS,
    START_TARGET_APP,
    TREAT,
    HOLD_PLACE,
    TUNE_RADIO,
    SONG_PARTS(toastsResult = false),
    UPDATE(toastsResult = false),
    LET_TV_IN,
}

data class Operation(
    val id: Long,
    val key: String,
    val kind: OperationKind,
    val subject: String,
    val found: Int = 0,
    val step: Int? = null,
    val steps: Int? = null,
    val playing: Boolean = false,
    val startedAtMs: Long = 0,
    val starting: Boolean = false,
    val retry: Retrying? = null,
    val detail: String? = null,
)

data class Retrying(val attempt: Int, val of: Int, val atMs: Long, val reason: String)

sealed interface OperationEnd {
    data class Done(val count: Int, val partial: Boolean = false, val note: String? = null) : OperationEnd
    data object Nothing : OperationEnd
    data class NothingBecause(val why: String) : OperationEnd

    /** [logged] is what the log says in place of a [why] that can quote what an AI was asked. */
    data class Failed(val why: String, val logged: String = why) : OperationEnd {
        constructor(failed: AskOutcome.Failed) : this(failed.reason, failed.forTheLog)

        override fun toString(): String = "Failed(why=$logged)"
    }

    data class Cancelled(val playing: Boolean) : OperationEnd
    data object Replaced : OperationEnd
}

data class Ended(val kind: OperationKind, val subject: String, val end: OperationEnd, val tookMs: Long)

class Operations(private val clock: () -> Long = System::currentTimeMillis) {
    private val live = MutableStateFlow<List<Operation>>(emptyList())
    val running: StateFlow<List<Operation>> = live.asStateFlow()

    private val finished = MutableSharedFlow<Ended>(extraBufferCapacity = ENDED_BUFFER)
    val ended: SharedFlow<Ended> = finished.asSharedFlow()

    private val jobs = ConcurrentHashMap<Long, Job>()
    private val numbers = AtomicLong()

    fun isRunning(key: String): Boolean = live.value.any { it.key == key }

    @Suppress("TooGenericExceptionCaught")
    suspend fun track(
        key: String,
        kind: OperationKind,
        subject: String,
        block: suspend (Progress) -> OperationEnd,
    ): OperationEnd {
        val id = numbers.incrementAndGet()
        val started = clock()
        live.update { it + Operation(id, key, kind, subject, startedAtMs = started) }
        jobs[id] = currentCoroutineContext().job
        Diag.log(TAG, "#$id started: $kind \"$subject\"")
        val progress = Progress(id)
        var end: OperationEnd? = null
        try {
            end = block(progress)
        } catch (cancelled: CancellationException) {
            end = OperationEnd.Cancelled(progress.playing())
            throw cancelled
        } catch (failure: Exception) {
            Diag.warn(TAG, "#$id $kind \"$subject\" failed", failure)
            end = OperationEnd.Failed(failure.message ?: failure.javaClass.simpleName)
        } finally {
            finish(id, kind, subject, end ?: OperationEnd.Failed("stopped by an error"), started)
        }
        return end
    }

    fun cancel(id: Long) {
        val job = jobs[id]
        Diag.log(TAG, "#$id cancel asked for${if (job == null) ", but it has already ended" else ""}")
        job?.cancel(CancellationException(CANCELLED_FROM_STRIP))
    }

    private fun finish(id: Long, kind: OperationKind, subject: String, end: OperationEnd, started: Long) {
        jobs.remove(id)
        live.update { list -> list.filterNot { it.id == id } }
        val took = clock() - started
        Diag.log(TAG, "#$id ended after ${took}ms: $kind \"$subject\" -> $end")
        finished.tryEmit(Ended(kind, subject, end, took))
    }

    inner class Progress internal constructor(private val id: Long) {
        fun report(
            found: Int? = null,
            step: Int? = null,
            steps: Int? = null,
            playing: Boolean? = null,
            starting: Boolean? = null,
        ) {
            live.update { list ->
                list.map { op ->
                    if (op.id != id) {
                        op
                    } else {
                        op.copy(
                            found = found ?: op.found,
                            step = step ?: op.step,
                            steps = steps ?: op.steps,
                            playing = playing ?: op.playing,
                            starting = starting ?: op.starting,
                        )
                    }
                }
            }
        }

        fun detail(text: String?) {
            live.update { list -> list.map { op -> if (op.id == id) op.copy(detail = text) else op } }
        }

        fun retrying(retry: Retrying?) {
            live.update { list -> list.map { op -> if (op.id == id) op.copy(retry = retry) else op } }
        }

        fun playing(): Boolean = live.value.firstOrNull { it.id == id }?.playing == true
    }

    internal companion object {
        const val TAG = "ops"
        const val CANCELLED_FROM_STRIP = "cancelled from the progress strip"
        private const val ENDED_BUFFER = 16
    }
}

suspend fun Operations?.tracking(
    key: String,
    kind: OperationKind,
    subject: String,
    block: suspend (Operations.Progress?) -> OperationEnd,
): OperationEnd = this?.track(key, kind, subject) { block(it) } ?: block(null)

@Suppress("TooGenericExceptionCaught")
suspend fun <T> Operations?.showing(
    key: String,
    label: String,
    kind: OperationKind = OperationKind.TASK,
    block: suspend () -> T,
): T {
    var answer: Result<T>? = null
    tracking(key, kind, label) {
        try {
            answer = Result.success(block())
            OperationEnd.Done(1)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            Diag.warn(Operations.TAG, "\"$label\" failed", failure)
            answer = Result.failure(failure)
            OperationEnd.Failed(failure.message ?: failure.javaClass.simpleName)
        }
    }
    return checkNotNull(answer) { "$label ended without an answer" }.getOrThrow()
}

suspend fun Operations?.showingEach(key: String, label: String, block: suspend () -> Unit) = coroutineScope {
    launch { showing(key, label, block = block) }.join()
}
