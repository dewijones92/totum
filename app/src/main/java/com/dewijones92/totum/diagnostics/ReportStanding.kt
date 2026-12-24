package com.dewijones92.totum.diagnostics

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.File
import java.util.concurrent.atomic.AtomicInteger

/** What still waits on this phone and why, kept up to date by the uploader for everything that shows or logs it. */
internal class ReportStanding(
    private val pending: () -> List<File>,
    private val signedIn: () -> Boolean,
    private val byItself: () -> Boolean,
    private val partSent: PartSentLog,
    private val now: () -> Long,
) {
    @Volatile var why: WaitReason? = null

    @Volatile var detailsWhy: WaitReason? = null

    @Volatile var detailsEnd: DetailsEnd? = null

    private val passes = AtomicInteger()
    private val waitingNow = MutableStateFlow(WaitingReports.NONE)
    val waiting: StateFlow<WaitingReports> = waitingNow.asStateFlow()

    fun passBegins() {
        passes.incrementAndGet()
    }

    fun passEnds() {
        passes.decrementAndGet()
        refresh()
    }

    fun refresh() {
        waitingNow.value = waitingFrom(pending())
    }

    private fun waitingFrom(files: List<File>): WaitingReports {
        if (files.isEmpty() || !signedIn()) return WaitingReports.NONE.copy(detailsEnd = detailsEnd)
        val (states, fresh) = files.partition { ReportReceipt(it).read() != null }
        val owed = states.size
        val shown = if (fresh.isEmpty()) setOf(PartSentLog.STATE) else fresh.map { it.name }.toSet()
        return WaitingReports(
            reports = files.size - owed,
            statesOnly = owed,
            kb = files.sumOf { it.length() } / DiagnosticsUploader.BYTES_PER_KB,
            willSendByItself = byItself(),
            why = why,
            detailsWhy = detailsWhy,
            detailsEnd = detailsEnd,
            sendingNow = passes.get() > 0,
            percentSent = partSent.all().filter { it.unfinished && it.name in shown }.maxOfOrNull { it.percent },
        )
    }

    /** For the state block of a report: what waits, and how far a part-sent one has got. */
    fun diagnostics(): Map<String, String> {
        val held = waitingFrom(pending())
        val partly = partSent.all().filter { it.unfinished }.joinToString("; ") {
            "${it.name}: ${it.have} of ${it.total} bytes (${it.percent}%), " +
                "last part ${(now() - it.atMs) / DiagnosticsUploader.MS_PER_SECOND} s ago"
        }
        return mapOf(
            "reports.waiting" to "${held.reports} report(s) to send, ${held.statesOnly} owed a state, ${held.kb} KB, " +
                "sending by itself=${held.willSendByItself}, reports because " +
                "${held.why?.logWords ?: "nothing has failed"}, states because " +
                "${held.detailsWhy?.logWords ?: "nothing has failed"}",
            "reports.partSent" to partly.ifEmpty { "none" },
        )
    }
}
