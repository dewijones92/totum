package com.dewijones92.totum.diagnostics

import android.content.Context
import androidx.core.content.edit
import com.dewijones92.totum.common.Diag
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.util.UUID

/**
 * Pending reports on disk. Written before any upload is attempted, because a crash is
 * usually the last thing the process does — a report held only in memory, or lost
 * mid-request, is a report you never see. Files are deleted only once the server has
 * accepted them, so a crash with no connectivity still arrives later.
 */
internal object DiagnosticsStore {

    internal const val MAX_PENDING = 50
    internal const val MAX_TOTAL_BYTES = 40L * 1024 * 1024
    internal const val MAX_AGE_DAYS = 14L
    internal const val STATE_CACHE_NAME = "state-cache.gz"
    internal const val PART_SENT_NAME = "part-sent.tsv"

    /** Not a ".json" name: [pendingIn] would send it as a report. */
    internal const val STATE_BUILDS_NAME = "state-builds.notes"
    internal const val REFUSED_DIR = "refused"
    internal const val WRITING_SUFFIX = ".partial"
    internal const val PARTIAL_MAX_AGE_HOURS = 1L
    private const val MAX_REFUSED = 20
    private const val STATE_CACHE_MAX_AGE_HOURS = 24L
    private const val MS_PER_HOUR = 60L * 60 * 1000
    private const val MS_PER_DAY = 24 * MS_PER_HOUR
    private const val BYTES_PER_MB = 1024L * 1024

    fun dir(context: Context): File =
        File(context.filesDir, "diagnostics").apply { mkdirs() }

    fun write(context: Context, report: JSONObject): File {
        val file = writeIn(dir(context), "${System.currentTimeMillis()}-${UUID.randomUUID()}.json", report.toString())
        prune(context)
        return file
    }

    internal fun writeWithoutDisplacing(
        dir: File,
        text: String,
        what: String,
        now: Long = System.currentTimeMillis(),
        name: String = "$now-${UUID.randomUUID()}.json",
    ): File? {
        val waiting = pendingIn(dir).filter { now - it.lastModified() <= MAX_AGE_DAYS * MS_PER_DAY }
        val waitingBytes = waiting.sumOf { it.length() }
        val bytes = text.toByteArray().size.toLong()
        val full = when {
            waiting.size >= MAX_PENDING ->
                "${waiting.size} report(s) are already waiting to be sent (at most $MAX_PENDING)"
            waitingBytes + bytes > MAX_TOTAL_BYTES ->
                "the ${waiting.size} report(s) waiting come to ${waitingBytes / BYTES_PER_MB} MB, and this one's " +
                    "${bytes / BYTES_PER_MB} MB would take them past ${MAX_TOTAL_BYTES / BYTES_PER_MB} MB"
            else -> null
        }
        if (full != null) {
            Diag.warn(
                "diagnostics",
                "dewidebug $what not written, so that no report still waiting is dropped for it: $full",
            )
            return null
        }
        return writeIn(dir, name, text)
    }

    internal fun writeIn(
        dir: File,
        name: String,
        text: String,
        writeBody: (File, String) -> Unit = { target, body -> target.writeText(body) },
    ): File {
        val partial = File(dir, name + WRITING_SUFFIX)
        val file = File(dir, name)
        writeBody(partial, text)
        if (!partial.renameTo(file)) {
            val bytes = partial.length()
            partial.delete()
            Diag.warn(
                "diagnostics",
                "report $name ($bytes bytes) could not be moved into place from ${partial.name}; it was not kept",
            )
            throw IOException("report $name could not be moved into place from ${partial.name}")
        }
        return file
    }

    fun pending(context: Context): List<File> = pendingIn(dir(context))

    fun pendingIn(dir: File): List<File> =
        dir.listFiles { f -> f.extension == "json" }?.sortedBy { it.name }.orEmpty()

    fun setAside(report: File, why: String): File? {
        val folder = File(report.parentFile, REFUSED_DIR)
        val target = File(folder, report.name)
        val moved = runCatching { folder.mkdirs() || folder.isDirectory }.getOrDefault(false) &&
            runCatching { report.renameTo(target) }.getOrDefault(false)
        if (!moved) {
            Diag.warn("diagnostics", "report ${report.name} could not be set aside ($why); it stays where it is")
            return null
        }
        Diag.warn(
            "diagnostics",
            "report ${report.name} (${target.length()} bytes) set aside in $REFUSED_DIR/, not sent again: $why",
        )
        folder.listFiles { f -> f.extension == "json" }.orEmpty().sortedBy { it.name }
            .dropLast(MAX_REFUSED).forEach { old ->
                if (old.delete()) {
                    Diag.warn("diagnostics", "refused report ${old.name} removed: more than $MAX_REFUSED set aside")
                }
            }
        return target
    }

    fun prune(context: Context): List<DroppedReport> = prune(dir(context), System.currentTimeMillis())

    /**
     * Keeps the newest. A phone offline for weeks must not hoard reports for ever, and a drop is
     * said in the log with its reason so "where did my report go" has an answer.
     */
    fun prune(dir: File, now: Long): List<DroppedReport> {
        val dropped = mutableListOf<DroppedReport>()
        var files = pendingIn(dir)
        fun drop(file: File, reason: String) {
            val bytes = file.length()
            file.delete()
            ReportReceipt(file).delete()
            dropped += DroppedReport(file.name, bytes, reason)
            Diag.warn("diagnostics", "dropped report ${file.name} ($bytes bytes) without sending it: $reason")
        }
        files.filter { now - it.lastModified() > MAX_AGE_DAYS * MS_PER_DAY }.forEach {
            drop(it, "older than $MAX_AGE_DAYS days")
        }
        files = pendingIn(dir)
        files.take(
            (files.size - MAX_PENDING).coerceAtLeast(0)
        ).forEach { drop(it, "more than $MAX_PENDING reports waiting") }
        files = pendingIn(dir)
        var total = files.sumOf { it.length() }
        for (file in files.dropLast(1)) {
            if (total <= MAX_TOTAL_BYTES) break
            total -= file.length()
            drop(file, "waiting reports came to more than ${MAX_TOTAL_BYTES / BYTES_PER_MB} MB")
        }
        sweepStrays(dir, now)
        return dropped
    }

    private fun sweepStrays(dir: File, now: Long) {
        dir.listFiles { f -> f.name.endsWith(".json.receipt") }.orEmpty().forEach { receipt ->
            val report = File(dir, receipt.name.removeSuffix(".receipt"))
            if (!report.exists() && receipt.delete()) {
                Diag.log("diagnostics", "receipt ${receipt.name} removed: its report has gone")
            }
        }
        dir.listFiles { f -> f.name.endsWith(WRITING_SUFFIX) }.orEmpty()
            .filter { now - it.lastModified() > PARTIAL_MAX_AGE_HOURS * MS_PER_HOUR }
            .forEach { partial ->
                val bytes = partial.length()
                if (partial.delete()) {
                    Diag.warn(
                        "diagnostics",
                        "half-written report ${partial.name} ($bytes bytes) removed: it was started more than " +
                            "$PARTIAL_MAX_AGE_HOURS hour(s) ago and never finished, so the process writing it died",
                    )
                }
            }
        val cache = File(dir, STATE_CACHE_NAME)
        if (cache.exists() && now - cache.lastModified() > STATE_CACHE_MAX_AGE_HOURS * MS_PER_HOUR && cache.delete()) {
            Diag.log(
                "diagnostics",
                "saved state $STATE_CACHE_NAME removed: it was more than $STATE_CACHE_MAX_AGE_HOURS hours old"
            )
        }
    }
}

internal data class DroppedReport(val name: String, val bytes: Long, val reason: String)

/** A stable per-install id, so reports from one device can be grouped. */
internal object InstallId {
    private const val PREFS = "totum_diagnostics"
    private const val KEY = "install_id"

    fun get(context: Context): String {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        return prefs.getString(KEY, null) ?: UUID.randomUUID().toString().also { id ->
            prefs.edit { putString(KEY, id) }
        }
    }
}
