package com.dewijones92.totum.data.diagnostics

import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.common.FirstUses
import com.dewijones92.totum.common.ReportRedactor
import com.dewijones92.totum.common.writeTextReplacing
import java.io.File
import java.time.Duration
import java.time.Instant

public data class ExitKey(val timestampMs: Long, val pid: Int)

public data class ExitMarker(val handled: Set<ExitKey>) {
    public fun encode(): String =
        handled.sortedWith(compareBy({ it.timestampMs }, { it.pid })).joinToString("\n") {
            "${it.timestampMs}\t${it.pid}"
        }

    public companion object {
        public fun parse(text: String): ExitMarker? {
            val keys = text.lines().filter { it.isNotBlank() }.map { line ->
                val parts = line.split('\t')
                if (parts.size != 2) return null
                ExitKey(parts[0].toLongOrNull() ?: return null, parts[1].toIntOrNull() ?: return null)
            }
            return ExitMarker(keys.toSet())
        }
    }
}

public interface ExitMarkerMemory {
    public fun load(): ExitMarker?

    public fun save(marker: ExitMarker)
}

public class InMemoryExitMarker(private var held: ExitMarker? = null) : ExitMarkerMemory {
    override fun load(): ExitMarker? = held

    override fun save(marker: ExitMarker) {
        held = marker
    }
}

public class FileExitMarker(private val file: File) : ExitMarkerMemory {
    override fun load(): ExitMarker? = if (file.exists()) ExitMarker.parse(file.readText()) else null

    override fun save(marker: ExitMarker) {
        file.writeTextReplacing(marker.encode())
    }
}

public data class ReportedExit(val exit: ProcessExit, val why: String, val trace: String)

public data class ExitReport(val headline: String, val message: String, val note: String, val exits: List<ReportedExit>)

public data class ExitRead(
    val held: Int,
    val fresh: List<ProcessExit>,
    val reported: List<ProcessExit>,
    val reportName: String?,
    val firstRead: Boolean,
    val notWritten: List<ProcessExit> = emptyList(),
)

public class ProcessExits(
    private val marker: ExitMarkerMemory,
    private val nowMs: () -> Long = System::currentTimeMillis,
    private val reportedCrashes: ReportedCrashes = InMemoryReportedCrashes(),
    private val redact: (String) -> String = ReportRedactor()::redact,
) {
    @Volatile
    private var seen: Map<String, String> = mapOf(KEY_LAST_READ to "not read yet in this process")

    @Volatile
    private var crashesNoted: List<ReportedCrash> = emptyList()

    private fun javaCrashReported(exit: ProcessExit): Boolean = ReportedCrashes.covers(crashesNoted, exit)

    private fun handlingOf(exit: ProcessExit): ExitHandling = ExitReasons.handlingOf(exit, javaCrashReported(exit))

    private fun whyHandled(exit: ProcessExit): String = ExitReasons.whyHandled(exit, javaCrashReported(exit))

    public fun diagnostics(): Map<String, String> = seen

    public fun notRead(why: String) {
        seen = mapOf(KEY_LAST_READ to "not read: $why")
        Diag.log(TAG, "dewidebug Android's record of why the process ended was not read: $why")
    }

    public fun handle(
        held: List<ProcessExit>,
        readTrace: (ProcessExit) -> ByteArray?,
        report: (ExitReport) -> String?,
    ): ExitRead {
        val newestFirst = held.sortedByDescending { it.timestampMs }
        val before = runCatching { marker.load() }.getOrElse {
            Diag.warn(TAG, "dewidebug the last exit marker could not be read, so every record is handled again", it)
            null
        }
        crashesNoted = runCatching { reportedCrashes.all() }.getOrElse {
            Diag.warn(TAG, "dewidebug the crashes our handler reported could not be read; Java crashes are sent", it)
            emptyList()
        }
        val fresh = newestFirst.filter { before == null || it.key() !in before.handled }
        val since = before?.let { "${it.handled.size} handled before, matched by end time and pid" }
            ?: "no marker: the first read on this install, so every record is handled"
        Diag.log(
            TAG,
            "dewidebug Android holds ${held.size} record(s) of how this app's processes ended; " +
                "${fresh.size} new since the last read ($since); our crash handler noted ${crashesNoted.size} " +
                "crash(es) it reported",
        )
        fresh.asReversed().forEach { Diag.log(TAG, line(it)) }
        val toReport = fresh.filter { handlingOf(it) == ExitHandling.REPORT }
        if (toReport.isNotEmpty()) {
            seen = diagnosticsOf(newestFirst, ExitRead(held.size, fresh, emptyList(), null, before == null), toReport)
        }
        val reportName = if (toReport.isEmpty()) null else send(toReport, readTrace, report)
        val handled = toReport.isEmpty() || reportName != null
        if (handled && fresh.isNotEmpty()) remember(held)
        if (!handled) {
            Diag.warn(
                TAG,
                "dewidebug the exit report could not be written; the marker is left so the next start tries again"
            )
        }
        val read = ExitRead(
            held.size,
            fresh,
            if (handled) toReport else emptyList(),
            reportName,
            before == null,
            notWritten = if (handled) emptyList() else toReport,
        )
        seen = diagnosticsOf(newestFirst, read)
        if (fresh.isNotEmpty()) {
            FirstUses.note(
                FirstUses.Feature.PROCESS_EXIT_READ,
                "held=${held.size} new=${fresh.size} firstRead=${before == null}",
                "${reportedWords(read)}; newest: ${ExitReasons.words(fresh.first().reason)}",
            )
        }
        return read
    }

    private fun reportedWords(read: ExitRead, writing: List<ProcessExit> = emptyList()): String = when {
        writing.isNotEmpty() -> "reported=${writing.size} in the report being written now"
        read.notWritten.isNotEmpty() ->
            "reported=0 (${read.notWritten.size} to report NOT written; the next start tries again)"
        else -> "reported=${read.reported.size}${read.reportName?.let { " in report $it" }.orEmpty()}"
    }

    private fun send(
        toReport: List<ProcessExit>,
        readTrace: (ProcessExit) -> ByteArray?,
        report: (ExitReport) -> String?,
    ): String? {
        val withTraces = toReport.mapIndexed { index, exit ->
            val trace = when {
                ExitTraces.neverRead(exit) -> ExitTraces.NATIVE_CRASH_TRACE
                index < MAX_TRACES ->
                    runCatching { ExitTraces.excerpt(readTrace(exit), redact = redact) }
                        .getOrElse { "the trace could not be read: $it" }
                else -> "not included: one report carries the traces of the newest $MAX_TRACES ends only"
            }
            ReportedExit(exit.copy(description = exit.description?.let(redact)), whyHandled(exit), trace)
        }
        val newest = toReport.first()
        val exitReport = ExitReport(
            headline = "process ended: ${ExitReasons.words(newest.reason)}",
            message = newest.description?.let(redact).orEmpty(),
            note = "Android's record of why this app's process ended, read when it next started: " +
                "${toReport.size} unexpected end(s) since the last read. " +
                toReport.joinToString("; ") { "${instant(it.timestampMs)} ${ExitReasons.words(it.reason)}" },
            exits = withTraces,
        )
        val name = runCatching { report(exitReport) }.getOrElse {
            Diag.warn(TAG, "dewidebug the exit report failed to write", it)
            null
        }
        Diag.log(
            TAG,
            "dewidebug ${toReport.size} unexpected end(s) ${name?.let { "written as report $it" } ?: "NOT written"}; " +
                "traces included for ${minOf(toReport.size, MAX_TRACES)}",
        )
        return name
    }

    private fun remember(held: List<ProcessExit>) {
        runCatching { marker.save(ExitMarker(held.map { it.key() }.toSet())) }
            .onFailure {
                Diag.warn(
                    TAG,
                    "dewidebug the exit marker could not be saved; these may be handled again",
                    it
                )
            }
    }

    public fun line(exit: ProcessExit): String =
        "dewidebug the process that ended at ${instant(exit.timestampMs)} " +
            "(${ago(exit.timestampMs)} before this read) " +
            "[pid ${exit.pid}, process ${exit.processName}] ended because: ${ExitReasons.words(exit.reason)}; " +
            "Android said: ${exit.description?.let { "\"${redact(it)}\"" } ?: "nothing"}; " +
            "${ExitReasons.statusWords(exit)}; " +
            "it was ${ExitReasons.importanceWords(exit.importance)}; memory pss=${exit.pssKb / KB}MB " +
            "rss=${exit.rssKb / KB}MB; ${whyHandled(exit)}"

    private fun diagnosticsOf(
        newestFirst: List<ProcessExit>,
        read: ExitRead,
        writing: List<ProcessExit> = emptyList(),
    ): Map<String, String> = mapOf(
        KEY_LAST_READ to "at ${instant(nowMs())}: Android holds ${read.held} record(s), ${read.fresh.size} new since " +
            "the last read${if (read.firstRead) " (the first read on this install)" else ""}; " +
            "${reportedWords(read, writing)}, " +
            "alreadyReported=${read.fresh.count { handlingOf(it) == ExitHandling.ALREADY_REPORTED }}, " +
            "loggedOnly=${read.fresh.count { handlingOf(it) == ExitHandling.LOG_ONLY }}",
        KEY_RECENT to newestFirst.take(RECENT_KEPT).joinToString(" | ") { exit ->
            "${instant(exit.timestampMs)} ${ExitReasons.words(exit.reason)} " +
                "[${ExitReasons.importanceWords(exit.importance)}, " +
                "pss=${exit.pssKb / KB}MB rss=${exit.rssKb / KB}MB, " +
                "${ExitReasons.statusWords(exit)}, pid ${exit.pid}] ${exit.description?.let(redact).orEmpty()} -> " +
                handlingOf(exit).short
        }.ifEmpty { "none: Android holds no record" },
    )

    private fun ProcessExit.key(): ExitKey = ExitKey(timestampMs, pid)

    private fun instant(ms: Long): String = Instant.ofEpochMilli(ms).toString()

    private fun ago(ms: Long): String {
        val seconds = Duration.ofMillis((nowMs() - ms).coerceAtLeast(0)).seconds
        return when {
            seconds >= S_PER_H -> "${seconds / S_PER_H} h ${seconds % S_PER_H / S_PER_MIN} min"
            seconds >= S_PER_MIN -> "${seconds / S_PER_MIN} min ${seconds % S_PER_MIN} s"
            else -> "$seconds s"
        }
    }

    public companion object {
        public const val TAG: String = "exits"
        public const val KEY_LAST_READ: String = "exits.lastRead"
        public const val KEY_RECENT: String = "exits.recent"
        public const val MAX_TRACES: Int = 3
        private const val RECENT_KEPT = 8
        private const val KB = 1024L
        private const val S_PER_MIN = 60L
        private const val S_PER_H = 3_600L
    }
}
