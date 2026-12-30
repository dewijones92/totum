package com.dewijones92.totum.common

import java.io.File
import java.io.IOException

/** One line for each id: the id, a tab and its value. A line that cannot be read costs that line alone. */
public class IdValueFile<V : Any>(
    private val file: File?,
    private val what: String,
    private val tag: String,
    private val textOf: (V) -> String = { it.toString() },
    private val valueOf: (String) -> V?,
) {
    public fun load(): Map<String, V> {
        val file = file?.takeIf { it.exists() } ?: return emptyMap()
        return try {
            val lines = file.readLines()
            val read = lines.mapNotNull(::entryOf).toMap()
            val lost = lines.count { entryOf(it) == null }
            if (lost > 0) file.keepAsideUnreadable(tag, "$lost of ${lines.size} lines of the $what cannot be read")
            read
        } catch (e: IOException) {
            Diag.warn(tag, "dewidebug the $what cannot be read; they start afresh", e)
            file.keepAsideUnreadable(tag, "the $what cannot be read")
            emptyMap()
        }
    }

    /** [current] is asked once it is this one's turn, so of two at the same time the last one written is the newest. */
    @Synchronized
    public fun save(current: () -> Map<String, V>) {
        val file = file ?: return
        try {
            file.writeTextReplacing(current().entries.joinToString("") { (id, value) -> "$id\t${textOf(value)}\n" })
        } catch (e: IOException) {
            Diag.warn(tag, "dewidebug the $what could not be saved; the file is as it was", e)
        }
    }

    private fun entryOf(line: String): Pair<String, V>? {
        val at = line.lastIndexOf('\t')
        return if (at < 0) null else valueOf(line.substring(at + 1))?.let { line.substring(0, at) to it }
    }
}
