package com.dewijones92.totum.diagnostics

import com.dewijones92.totum.common.Breadcrumbs
import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.common.Vitals
import com.dewijones92.totum.common.writeTextReplacing
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import java.io.File
import java.io.IOException

/**
 * The newest log lines on disk, one JSON object a line, so a killed app can still say what it was doing. New lines are
 * added at the end; now and then the file is made short again through a new file and a rename.
 */
internal class EventTail(
    private val file: File,
    private val keep: Int = KEEP,
    private val keptKeep: Int = Breadcrumbs.KEPT_MAX_ENTRIES,
    private val tidyAfter: Int = TIDY_AFTER,
    private val everyMs: Long = SAVE_EVERY_MS,
    private val replace: (File, String) -> Unit = { file, text -> file.writeTextReplacing(text) },
    private val snapshot: () -> List<Breadcrumbs.Entry> = Breadcrumbs::snapshot,
) {
    @Serializable
    private class Saved(val atEpochMs: Long, val tag: String, val message: String)

    private class Read(val entries: List<Breadcrumbs.Entry>, val skipped: Int, val how: String)

    private var inTheFile: Set<Long>? = null
    private var addedSinceTidy = 0

    fun restore() {
        val read = read()
        val saved = newestOf(read.entries)
        if (read.skipped > 0) {
            Diag.warn("diagnostics", "dewidebug event tail: ${read.skipped} unreadable line(s) skipped (${read.how})")
        }
        if (saved.isEmpty()) {
            Diag.log("diagnostics", "no event tail from before this start (first start, or nothing was saved)")
            return
        }
        Breadcrumbs.restore(saved)
        Diag.log(
            "diagnostics",
            "restored ${saved.size} event(s) from before this start, marked " +
                "\"${Breadcrumbs.BEFORE_RESTART.trim()}\"; the last was at " +
                "${Breadcrumbs.formatTime(saved.maxOf { it.atEpochMs })} " +
                "[${read.entries.size} in the file, ${read.how}]",
        )
    }

    private fun read(): Read {
        val text = try {
            if (file.isFile) file.readText() else ""
        } catch (e: IOException) {
            Diag.warn("diagnostics", "the event tail from before the restart could not be read", e)
            ""
        }
        if (text.startsWith("[")) return Read(oneList(text), 0, "written as one list by an older version")
        val lines = text.lines().filter { it.isNotBlank() }
        val entries = lines.mapNotNull(::entryIn)
        return Read(entries, lines.size - entries.size, "one line each")
    }

    private fun oneList(text: String): List<Breadcrumbs.Entry> = try {
        JSON.decodeFromString(LIST, text).map(::entryOf)
    } catch (e: SerializationException) {
        Diag.warn("diagnostics", "the event tail from before the restart is unreadable; dropped", e)
        emptyList()
    }

    private fun entryIn(line: String): Breadcrumbs.Entry? = try {
        entryOf(JSON.decodeFromString(Saved.serializer(), line))
    } catch (ignored: SerializationException) {
        null
    }

    private fun entryOf(saved: Saved) = Breadcrumbs.Entry(saved.atEpochMs, saved.tag, saved.message)

    private fun newestOf(entries: List<Breadcrumbs.Entry>): List<Breadcrumbs.Entry> {
        val (longKept, ordinary) = entries.partition { it.tag in Breadcrumbs.KEPT_TAGS }
        return (ordinary.takeLast(keep) + Breadcrumbs.shared(longKept, keptKeep))
            .sortedWith(compareBy({ it.atEpochMs }, { it.seq }))
    }

    fun save(): Boolean {
        val now = snapshot().filter { it.tag != Breadcrumbs.RING_TAG }
        val before = inTheFile
        val fresh = if (before == null) now else now.filter { it.seq !in before }
        if (fresh.isEmpty()) return false
        return try {
            if (before == null) writeWhole(now) else add(fresh)
            inTheFile = now.mapTo(HashSet()) { it.seq }
            if (addedSinceTidy >= tidyAfter) writeWhole(now)
            true
        } catch (e: IOException) {
            inTheFile = null
            Diag.warn("diagnostics", "the event tail could not be saved", e)
            false
        }
    }

    private fun add(fresh: List<Breadcrumbs.Entry>) {
        val newest = newestOf(fresh)
        val bytes = textOf(newest).toByteArray()
        file.appendBytes(bytes)
        addedSinceTidy += newest.size
        Vitals.add("eventTail.bytesAdded", bytes.size.toLong())
    }

    private fun writeWhole(now: List<Breadcrumbs.Entry>) {
        replace(file, textOf(newestOf(now)))
        addedSinceTidy = 0
        Vitals.add("eventTail.wholeWrites")
    }

    private fun textOf(entries: List<Breadcrumbs.Entry>): String = entries.joinToString("") {
        JSON.encodeToString(Saved.serializer(), Saved(it.atEpochMs, it.tag, it.message)) + "\n"
    }

    fun start(scope: CoroutineScope) {
        scope.launch(Dispatchers.IO) {
            while (true) {
                delay(everyMs)
                save()
            }
        }
    }

    private companion object {
        const val KEEP = 300
        const val TIDY_AFTER = 1_000
        const val SAVE_EVERY_MS = 10_000L
        val JSON = Json { ignoreUnknownKeys = true }
        val LIST = ListSerializer(Saved.serializer())
    }
}
