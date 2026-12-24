package com.dewijones92.totum.diagnostics

import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.common.writeTextReplacing
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File
import java.time.Instant

@Serializable
internal data class StateBuildRecord(
    val begun: BegunBuild? = null,
    val unfinishedFor: List<String> = emptyList(),
    val recent: List<String> = emptyList(),
    val notBegun: String? = null,
    val lastUnfinished: String? = null,
    val sentWithout: List<String> = emptyList(),
)

@Serializable
internal data class BegunBuild(val atMs: Long, val reports: List<String>, val stage: String, val memory: String)

/**
 * Notes on disk that a state build began and how it ended. A note with no end, found by the next process, means that
 * the app ended during the build. The reports it was for are then handed out once by [takeUnfinished], to be counted
 * where every other attempt is counted.
 */
internal class StateBuildJournal(private val file: File?, private val now: () -> Long = System::currentTimeMillis) {

    private val json = Json { ignoreUnknownKeys = true }
    private var record = afterRestart(load())

    @Synchronized
    fun begin(reports: List<String>, memory: String) =
        save(record.copy(begun = BegunBuild(now(), reports, "starting", memory)))

    @Synchronized
    fun reached(stage: String, memory: String) {
        record.begun?.let { save(record.copy(begun = it.copy(stage = stage, memory = memory))) }
    }

    @Synchronized
    fun finished(words: String) = ended("✅ ${at(now())}: $words")

    @Synchronized
    fun stopped(words: String) = ended("⏹️ ${at(now())}: $words")

    @Synchronized
    fun notBegun(words: String) = save(record.copy(notBegun = "⏳ ${at(now())}: not begun $words"))

    private fun ended(line: String) =
        save(record.copy(begun = null, recent = (record.recent + line).takeLast(KEPT)))

    /** What a dump says about the builds before it, oldest first, also those that never got to their end. */
    @Synchronized
    fun earlier(): List<String> = record.recent + listOfNotNull(record.notBegun, record.lastUnfinished)

    @Synchronized
    fun takeUnfinished(): List<String> = record.unfinishedFor.also {
        if (it.isNotEmpty()) save(record.copy(unfinishedFor = emptyList()))
    }

    @Synchronized
    fun wentWithout(report: String) =
        save(record.copy(sentWithout = (record.sentWithout + "⚠️ ${at(now())}: $report").takeLast(KEPT)))

    @Synchronized
    fun diagnostics(): Map<String, String> = mapOf(
        "stateDump.last" to (record.recent.lastOrNull() ?: "▫️ none built yet"),
        "stateDump.earlier" to record.recent.dropLast(1).joinToString(" | ").ifEmpty { "▫️ none" },
        "stateDump.notBegun" to (record.notBegun ?: "▫️ none"),
        "stateDump.lastUnfinished" to (record.lastUnfinished ?: "▫️ none"),
        "stateDump.sentWithout" to record.sentWithout.joinToString("; ").ifEmpty { "▫️ none" },
    )

    private fun afterRestart(found: StateBuildRecord): StateBuildRecord {
        val begun = found.begun ?: return found
        val words = "⚠️ ${at(begun.atMs)}: the app ended while a state was being built, " +
            "at the stage \"${begun.stage}\" (${begun.memory}), for ${begun.reports}"
        Diag.warn("diagnostics", "dewidebug $words")
        return found.copy(begun = null, unfinishedFor = found.unfinishedFor + begun.reports, lastUnfinished = words)
            .also(::write)
    }

    private fun load(): StateBuildRecord {
        val saved = file?.takeIf { it.exists() } ?: return StateBuildRecord()
        return runCatching { json.decodeFromString(StateBuildRecord.serializer(), saved.readText()) }
            .onFailure { Diag.warn("diagnostics", "dewidebug the notes on state builds could not be read", it) }
            .getOrDefault(StateBuildRecord())
    }

    private fun save(next: StateBuildRecord) {
        record = next
        write(next)
    }

    private fun write(next: StateBuildRecord) {
        runCatching { file?.writeTextReplacing(json.encodeToString(StateBuildRecord.serializer(), next)) }
            .onFailure { Diag.warn("diagnostics", "dewidebug the notes on state builds could not be saved", it) }
    }

    private companion object {
        const val KEPT = 5
    }
}

private fun at(ms: Long): String = Instant.ofEpochMilli(ms).toString()
