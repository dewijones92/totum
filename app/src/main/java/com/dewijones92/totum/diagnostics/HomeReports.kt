package com.dewijones92.totum.diagnostics

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

interface HomeReports {
    fun sendPending(onDone: (UploadOutcome) -> Unit)

    fun sendState(onDone: (StateSend) -> Unit)

    suspend fun stateDump(): ByteArray?

    val waiting: StateFlow<WaitingReports>

    /** How a report just handed over stands, for when the wait for an answer is over and there is none yet. */
    fun stillWaiting(): ReportFate =
        ReportFate.WillRetry(waiting.value.reports.coerceAtLeast(1), retriesByItself(), waiting.value.why)

    fun refreshWaiting()

    fun retriesByItself(): Boolean

    suspend fun drainInBackground(): DrainVerdict
}

internal class UploaderHomeReports(
    private val uploader: DiagnosticsUploader,
    private val dumps: StateDumpSource,
) : HomeReports {
    override fun sendPending(onDone: (UploadOutcome) -> Unit) = uploader.sendDiagnosticsNow(onDone = onDone)

    override fun sendState(onDone: (StateSend) -> Unit) = uploader.sendStateNow(onDone)

    override suspend fun stateDump(): ByteArray? = dumps.gzipped()

    override val waiting: StateFlow<WaitingReports> get() = uploader.waiting

    override fun refreshWaiting() = uploader.refreshWaiting()

    override fun retriesByItself(): Boolean = uploader.retriesByItself()

    override suspend fun drainInBackground(): DrainVerdict =
        BackgroundDrain.verdictOf(uploader.drain(DrainTrigger.BACKGROUND))
}

object NoHomeReports : HomeReports {
    override fun sendPending(onDone: (UploadOutcome) -> Unit) = onDone(UploadOutcome(sent = 0, kept = 0))

    override fun sendState(onDone: (StateSend) -> Unit) = onDone(StateSend.NotSignedIn)

    override suspend fun stateDump(): ByteArray? = null

    override val waiting: StateFlow<WaitingReports> = MutableStateFlow(WaitingReports.NONE)

    override fun refreshWaiting() = Unit

    override fun retriesByItself(): Boolean = false

    override suspend fun drainInBackground(): DrainVerdict = DrainVerdict.DONE
}
