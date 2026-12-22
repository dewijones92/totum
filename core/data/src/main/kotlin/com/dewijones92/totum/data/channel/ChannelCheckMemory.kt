package com.dewijones92.totum.data.channel

import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.common.writeTextReplacing
import java.io.File
import java.time.Instant

public data class ChannelCheckNotes(
    val failedAt: Map<String, Instant> = emptyMap(),
    val serverErrorsAt: Instant? = null,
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
            notes.failedAt.map { (id, at) -> "$FAILED\t$id\t${at.toEpochMilli()}" }
        runCatching { file.writeTextReplacing(lines.joinToString("\n")) }
            .onFailure { Diag.warn(TAG, "dewidebug the channel check's failures were not saved: $it") }
    }

    private fun parse(lines: List<String>): ChannelCheckNotes {
        var wall: Instant? = null
        val failed = mutableMapOf<String, Instant>()
        lines.map { it.split('\t') }.forEach { parts ->
            when {
                parts.size == WALL_FIELDS && parts[0] == WALL ->
                    wall = parts[1].toLongOrNull()?.let(Instant::ofEpochMilli)
                parts.size == FAILED_FIELDS && parts[0] == FAILED ->
                    parts[2].toLongOrNull()?.let { failed[parts[1]] = Instant.ofEpochMilli(it) }
            }
        }
        return ChannelCheckNotes(failed, wall)
    }

    private companion object {
        const val TAG = "subs"
        const val WALL = "server-errors"
        const val FAILED = "failed"
        const val WALL_FIELDS = 2
        const val FAILED_FIELDS = 3
    }
}
