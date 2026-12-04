package com.dewijones92.totum.phonemedia

import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.data.phone.google.GooglePhotosPicker
import com.dewijones92.totum.data.phone.google.PickerState
import com.dewijones92.totum.operations.OperationEnd
import com.dewijones92.totum.operations.OperationKind
import com.dewijones92.totum.operations.Operations
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

class GooglePhotosPicks(
    val picker: GooglePhotosPicker,
    private val operations: Operations,
    private val scope: CoroutineScope,
    private val subject: String = "Google Photos",
    private val keepAlive: PickKeepAlive = PickKeepAlive.None,
) {
    @Volatile
    private var job: Job? = null

    fun start() {
        if (job?.isActive == true || picker.state.value.busy) {
            Diag.log("google-photos", "a pick is already running; the tap changed nothing")
            return
        }
        Diag.log("google-photos", "a pick was started from the Google Photos tab")
        guarded("begin") { keepAlive.begin(::cancel) }
        val started = scope.launch {
            val phases = launch {
                picker.state.map { it.phase() }.filterNotNull().distinctUntilChanged()
                    .collect { phase -> guarded("update to $phase") { keepAlive.update(phase) } }
            }
            try {
                operations.track("google-photos-pick", OperationKind.IMPORT_PHOTOS, subject) { progress ->
                    val end = picker.pick { found, step, steps ->
                        progress.report(found = found, step = step, steps = steps)
                    }
                    when (end) {
                        is PickerState.Finished -> OperationEnd.Done(end.imported)
                        is PickerState.Failed -> OperationEnd.Failed(end.reason)
                        PickerState.Expired ->
                            OperationEnd.Failed("⌛ The Google Photos page timed out before anything was chosen")
                        PickerState.NeedsSetup -> OperationEnd.Failed("⚙️ Google Photos is not set up in this build")
                        else -> OperationEnd.Nothing
                    }
                }
            } finally {
                phases.cancel()
            }
        }
        job = started
        started.invokeOnCompletion { cause ->
            guarded("end") { keepAlive.end(endedBecause(cause)) }
        }
    }

    fun cancel() {
        Diag.log("google-photos", "the pick was cancelled from the Google Photos tab")
        job?.cancel()
    }

    private fun endedBecause(cause: Throwable?): String = when (cause) {
        null -> "finished, the picker is now ${picker.state.value::class.simpleName}"
        is CancellationException -> "cancelled"
        else -> "failed with ${cause.javaClass.simpleName}"
    }

    private fun guarded(what: String, block: () -> Unit) {
        runCatching(block).onFailure { Diag.warn("google-photos", "the sign-in hold could not $what", it) }
    }
}
