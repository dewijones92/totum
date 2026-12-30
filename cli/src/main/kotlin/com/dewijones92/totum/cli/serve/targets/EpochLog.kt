package com.dewijones92.totum.cli.serve.targets

import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.common.keepAsideUnreadable
import com.dewijones92.totum.common.writeTextReplacing
import com.dewijones92.totum.data.targets.TargetsJson
import kotlinx.serialization.KSerializer
import kotlinx.serialization.Serializable
import java.io.File
import java.util.UUID

internal class EpochLog<T>(
    private val file: File,
    private val rowSerializer: KSerializer<T>,
    private val what: String,
    private val ownerOnly: Boolean = false,
) {
    /** From the moment that this file's rights could not be changed until it is written anew. */
    @Volatile
    private var othersCanRead = false

    @Serializable
    private data class Header(val epoch: String, val highWater: Long)

    class Opened<T>(
        val epoch: String,
        val highWater: Long,
        val rows: List<T>,
        val rewrite: Boolean,
        val how: String,
    )

    fun append(rows: List<T>, orElse: () -> Unit) {
        if (othersCanRead) return orElse()
        runCatching { file.appendText(rows.joinToString("") { line(it) + "\n" }) }
            .onFailure {
                Diag.warn(
                    "targets",
                    "dewidebug $what: could not append to ${file.name}: $it; rewriting the whole file so its header " +
                        "holds the last number and none a phone may hold is given out again",
                )
                orElse()
            }
    }

    fun rewrite(epoch: String, latest: Long, rows: List<T>) {
        val text = buildString {
            append(TargetsJson.encodeToString(Header.serializer(), Header(epoch, latest))).append('\n')
            rows.forEach { append(line(it)).append('\n') }
        }
        runCatching { file.writeTextReplacing(text, ownerOnly = ownerOnly) }
            .onSuccess { othersCanRead = false }
            .onFailure { Diag.warn("targets", "dewidebug $what: could not rewrite ${file.name}: $it") }
    }

    private fun line(row: T) = TargetsJson.encodeToString(rowSerializer, row)

    fun open(): Opened<T> {
        if (!file.exists()) return fresh("no file yet, so a new log starts")
        othersCanRead = ownerOnly && !(file.setReadable(false, false) && file.setReadable(true, true))
        val text = runCatching { file.readText() }.getOrElse {
            file.keepAsideUnreadable("targets", "the $what could not be read")
            return fresh("the file could not be read, kept aside, a new log starts")
        }
        val lines = text.lines()
        val header = lines.firstOrNull()?.let {
            runCatching { TargetsJson.decodeFromString(Header.serializer(), it) }.getOrNull()
        }
        if (header == null) {
            file.keepAsideUnreadable("targets", "the $what has no readable header")
            return fresh("the first line was not a header, the file was kept aside, a new log starts")
        }
        var skipped = 0
        val rows = lines.drop(1).filter { it.isNotBlank() }.mapNotNull { row ->
            runCatching { TargetsJson.decodeFromString(rowSerializer, row) }.getOrElse {
                skipped++
                null
            }
        }
        if (skipped > 0) {
            Diag.warn("targets", "dewidebug $what: $skipped unreadable line(s) in ${file.name} skipped")
        }
        val torn = !text.endsWith('\n')
        val ending = (if (torn) ", no newline at the end" else "") +
            if (othersCanRead) ", its rights could not be changed, so it is written anew" else ""
        return Opened(
            header.epoch,
            header.highWater,
            rows,
            rewrite = skipped > 0 || torn || othersCanRead,
            how = "read from the file, $skipped line(s) skipped$ending",
        )
    }

    private fun fresh(how: String) =
        Opened<T>(UUID.randomUUID().toString(), 0L, emptyList(), rewrite = true, how = how)
}
