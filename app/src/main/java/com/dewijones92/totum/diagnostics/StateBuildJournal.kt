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
    val unfinished: Map<String, Int> = emptyMap(),
    val last: String? = null,
    val lastUnfinished: String? = null,
    val sentWithout: List<String> = emptyList(),
)

@Serializable
internal data class BegunBuild(val atMs: Long, val reports: List<String>, val stage: String, val memory: String)

/**
 * Notes on disk that a state build began and how it ended. A note with no end, found by the next process, means that
 * the app ended during the build. Every report that was waiting for that state then counts one unfinished build.
 */
internal class StateBuildJournal(private val file: File?, private val now: () -> Long = System::currentTimeMillis) {

    private val json = Json { ignoreUnknownKeys = true }
    private var record = afterRestart(load())

    @Synchronized
    fun begin(reports: List<String>, memory: String) = save(
        record.copy(
            begun = BegunBuild(now(), reports, "starting", memory),
            unfinished = record.unfinished.filterKeys { it in reports },
        ),
    )

    @Synchronized
    fun reached(stage: String, memory: String) {
        record.begun?.let { save(record.copy(begun = it.copy(stage = stage, memory = memory))) }
    }

    @Synchronized
    fun finished(words: String) =
        save(record.copy(begun = null, unfinished = emptyMap(), last = "✅ ${at(now())}: $words"))

    @Synchronized
    fun stopped(words: String) = save(record.copy(begun = null, last = "⏹️ ${at(now())}: $words"))

    /** Why no more builds are tried for [report], or null while there is no reason to stop. */
    @Synchronized
    fun giveUpOn(report: String): String? {
        val times = record.unfinished[report] ?: 0
        if (times < MOST_UNFINISHED) return null
        val why = "the app ended $times times while the state was being built, so it is not tried again"
        save(
            record.copy(
                unfinished = record.unfinished - report,
                sentWithout = (record.sentWithout + "⚠️ ${at(now())}: $report, $why").takeLast(GIVEN_UP_KEPT),
            ),
        )
        return why
    }

    @Synchronized
    fun diagnostics(): Map<String, String> = mapOf(
        "stateDump.last" to (record.last ?: "▫️ none built yet"),
        "stateDump.lastUnfinished" to (record.lastUnfinished ?: "▫️ none"),
        "stateDump.sentWithout" to record.sentWithout.joinToString("; ").ifEmpty { "▫️ none" },
    )

    private fun afterRestart(found: StateBuildRecord): StateBuildRecord {
        val begun = found.begun ?: return found
        val counts = found.unfinished + begun.reports.associateWith { (found.unfinished[it] ?: 0) + 1 }
        val words = "⚠️ ${at(begun.atMs)}: the app ended while a state was being built, " +
            "at the stage \"${begun.stage}\" (${begun.memory}); unfinished builds by waiting report: $counts"
        Diag.warn("diagnostics", "dewidebug $words")
        return found.copy(begun = null, unfinished = counts, lastUnfinished = words).also(::write)
    }

    private fun load(): StateBuildRecord {
        if (file == null || !file.exists()) return StateBuildRecord()
        return runCatching { json.decodeFromString(StateBuildRecord.serializer(), file.readText()) }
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

    private fun at(ms: Long): String = Instant.ofEpochMilli(ms).toString()

    private companion object {
        const val MOST_UNFINISHED = 2
        const val GIVEN_UP_KEPT = 5
    }
}
