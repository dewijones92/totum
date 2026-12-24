package com.dewijones92.totum.data.channel

import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.common.writeTextReplacing
import java.io.File
import java.time.Instant

public data class ChannelCheckNotes(
    val failedAt: Map<String, Instant> = emptyMap(),
    val serverErrorsAt: Instant? = null,
    val answeredServerError: Set<String> = emptySet(),
)

public interface ChannelCheckMemory {
    public fun load(): ChannelCheckNotes

    public fun save(notes: ChannelCheckNotes)
}

public class InMemoryChannelCheckMemory(private var notes: ChannelCheckNotes = ChannelCheckNotes()) :
    ChannelCheckMemory {
    override fun load(): ChannelCheckNotes = notes

    override fun save(notes: ChannelCheckNotes) {
        this.notes = notes
    }
}

public class FileChannelCheckMemory(private val file: File) : ChannelCheckMemory {
    override fun load(): ChannelCheckNotes {
        if (!file.exists()) return ChannelCheckNotes()
        return runCatching { parse(file.readLines()) }.getOrElse {
            Diag.warn(TAG, "dewidebug the channel check's remembered failures are unreadable; starting afresh: $it")
            ChannelCheckNotes()
        }
    }

    override fun save(notes: ChannelCheckNotes) {
        val lines = listOfNotNull(notes.serverErrorsAt?.let { "$WALL\t${it.toEpochMilli()}" }) +
            notes.failedAt.map { (id, at) ->
                "${if (id in notes.answeredServerError) FAILED_5XX else FAILED}\t$id\t${at.toEpochMilli()}"
            }
        runCatching { file.writeTextReplacing(lines.joinToString("\n")) }
            .onFailure { Diag.warn(TAG, "dewidebug the channel check's failures were not saved: $it") }
    }

    private fun parse(lines: List<String>): ChannelCheckNotes {
        var wall: Instant? = null
        val failed = mutableMapOf<String, Instant>()
        val answeredServerError = mutableSetOf<String>()
        val records = lines.filter { it.isNotBlank() }
        val skipped = records.map { it.split('\t') }.count { parts ->
            val read = when {
                parts.size == WALL_FIELDS && parts[0] == WALL ->
                    parts[1].toLongOrNull()?.let(Instant::ofEpochMilli)?.also { wall = it }
                parts.size == FAILED_FIELDS && parts[0] in FAILURES ->
                    parts[2].toLongOrNull()?.let(Instant::ofEpochMilli)?.also {
                        failed[parts[1]] = it
                        if (parts[0] == FAILED_5XX) answeredServerError += parts[1]
                    }
                else -> null
            }
            read == null
        }
        if (skipped > 0) {
            Diag.warn(
                TAG,
                "dewidebug the channel check's remembered failures: $skipped of ${records.size} line(s) could not " +
                    "be read and were skipped; kept ${failed.size} failure(s) and " +
                    (wall?.let { "the wall at $it" } ?: "no wall"),
            )
        }
        return ChannelCheckNotes(failed, wall, answeredServerError)
    }

    private companion object {
        const val TAG = "subs"
        const val WALL = "server-errors"
        const val FAILED = "failed"
        const val FAILED_5XX = "failed-5xx"
        val FAILURES = setOf(FAILED, FAILED_5XX)
        const val WALL_FIELDS = 2
        const val FAILED_FIELDS = 3
    }
}
