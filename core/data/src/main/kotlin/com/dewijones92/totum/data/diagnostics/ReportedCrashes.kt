package com.dewijones92.totum.data.diagnostics

import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.common.writeTextReplacing
import java.io.File

public data class ReportedCrash(val pid: Int, val atMs: Long)

public interface ReportedCrashes {
    public fun note(pid: Int, atMs: Long)

    public fun all(): List<ReportedCrash>

    public fun covers(exit: ProcessExit): Boolean = covers(all(), exit)

    public companion object {
        public const val DEATH_WITHIN_MS: Long = 10 * 60_000L
        public const val KEEP: Int = 32

        public fun covers(noted: List<ReportedCrash>, exit: ProcessExit): Boolean =
            noted.any { it.pid == exit.pid && exit.timestampMs - it.atMs in 0..DEATH_WITHIN_MS }
    }
}

public class InMemoryReportedCrashes : ReportedCrashes {
    private val noted = mutableListOf<ReportedCrash>()

    override fun note(pid: Int, atMs: Long) {
        synchronized(noted) { noted += ReportedCrash(pid, atMs) }
    }

    override fun all(): List<ReportedCrash> = synchronized(noted) { noted.toList() }
}

public class FileReportedCrashes(private val file: File, private val keep: Int = ReportedCrashes.KEEP) :
    ReportedCrashes {
    @Synchronized
    override fun note(pid: Int, atMs: Long) {
        val kept = (all() + ReportedCrash(pid, atMs)).takeLast(keep)
        file.writeTextReplacing(kept.joinToString("\n") { "${it.pid}\t${it.atMs}" })
    }

    @Synchronized
    override fun all(): List<ReportedCrash> {
        if (!file.exists()) return emptyList()
        return runCatching {
            file.readLines().mapNotNull { line ->
                val parts = line.split('\t')
                val pid = parts.getOrNull(0)?.toIntOrNull()
                val at = parts.getOrNull(1)?.toLongOrNull()
                if (parts.size == FIELDS && pid != null && at != null) ReportedCrash(pid, at) else null
            }
        }.getOrElse {
            Diag.warn(ProcessExits.TAG, "dewidebug the list of crashes our handler reported is unreadable: $it")
            emptyList()
        }
    }

    private companion object {
        const val FIELDS = 2
    }
}
