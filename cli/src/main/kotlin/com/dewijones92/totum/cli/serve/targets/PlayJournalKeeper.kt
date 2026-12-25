package com.dewijones92.totum.cli.serve.targets

import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.common.keepAsideUnreadable
import com.dewijones92.totum.common.writeTextReplacing
import com.dewijones92.totum.data.targets.TargetLook
import com.dewijones92.totum.data.targets.TargetPlayBegan
import com.dewijones92.totum.data.targets.TargetPlayEntry
import com.dewijones92.totum.data.targets.TargetPlayJournal
import com.dewijones92.totum.data.targets.TargetPlayTracker
import com.dewijones92.totum.data.targets.TargetPlaysAnswer
import com.dewijones92.totum.data.targets.TargetState
import com.dewijones92.totum.data.targets.TargetsJson
import kotlinx.serialization.Serializable
import java.io.File
import java.util.UUID

internal class PlayJournalKeeper private constructor(
    private val file: File,
    private val journal: TargetPlayJournal,
    private val clock: () -> Long,
) {
    private val tracker = TargetPlayTracker("pi")
    private var quietAnswers = 0

    @Serializable
    private data class Header(val epoch: String, val highWater: Long)

    fun noteWholeLook(looks: List<TargetLook>, why: String) = noted(tracker.noteWholeLook(looks, why).began, why)

    fun noteOne(state: TargetState) = noted(tracker.noteOne(state).began, "state of ${state.target.label}")

    private fun noted(began: List<TargetPlayBegan>, why: String) {
        if (began.isEmpty()) return
        synchronized(this) {
            val added = journal.append(began)
            runCatching { file.appendText(added.joinToString("") { line(it) + "\n" }) }
                .onFailure {
                    Diag.warn(
                        "targets",
                        "dewidebug plays journal: could not append to ${file.name}: $it; rewriting the whole file so " +
                            "its header holds #${journal.latest} and no number a phone may hold is given out again",
                    )
                    rewrite()
                }
            added.forEach {
                Diag.log(
                    "targets",
                    "dewidebug plays journal: #${it.seq} ${it.item.itemId} began playing on ${it.label} " +
                        "(${it.targetId}) at ${it.atMs}; appended ($why) " +
                        "[holds ${journal.size}, epoch ${journal.epoch}]",
                )
            }
            prune()
        }
    }

    @Synchronized
    private fun prune() {
        val gone = journal.prune()
        if (gone.isEmpty()) return
        Diag.log(
            "targets",
            "dewidebug plays journal: pruned ${gone.size} play(s) (#${gone.first().seq} to #${gone.last().seq}) " +
                "over ${TargetPlayJournal.MAX_PLAYS} plays or ${TargetPlayJournal.MAX_AGE_MS / DAY_MS} days; " +
                "${journal.size} kept, latest #${journal.latest}",
        )
        rewrite()
    }

    private fun rewrite() {
        val text = buildString {
            append(TargetsJson.encodeToString(Header.serializer(), Header(journal.epoch, journal.latest))).append('\n')
            journal.all().forEach { append(line(it)).append('\n') }
        }
        runCatching { file.writeTextReplacing(text) }
            .onFailure { Diag.warn("targets", "dewidebug plays journal: could not rewrite ${file.name}: $it") }
    }

    private fun line(entry: TargetPlayEntry) = TargetsJson.encodeToString(TargetPlayEntry.serializer(), entry)

    @Synchronized
    fun answer(after: Long?): TargetPlaysAnswer {
        val answer = journal.answer(after)
        if (answer.plays.isNotEmpty() || after == null || ++quietAnswers % QUIET_LOG_EVERY == 1) {
            val empties = if (answer.plays.isEmpty()) " [$quietAnswers empty, logged 1 in $QUIET_LOG_EVERY]" else ""
            Diag.log(
                "targets",
                "dewidebug plays journal: asked after ${after ?: "nothing (the head only)"}: answered " +
                    "${answer.plays.size} play(s), latest #${answer.latest}, epoch ${answer.epoch}$empties",
            )
        }
        return answer
    }

    companion object {
        private const val DAY_MS = 24L * 60 * 60 * 1000
        private const val QUIET_LOG_EVERY = 30

        fun open(file: File, clock: () -> Long = System::currentTimeMillis): PlayJournalKeeper {
            val loaded = load(file)
            val journal = TargetPlayJournal(
                loaded.epoch,
                loaded.highWater + 1,
                loaded.entries,
                clock,
            )
            Diag.log(
                "targets",
                "dewidebug plays journal: opened ${file.name}: epoch ${journal.epoch}, ${journal.size} play(s), " +
                    "latest #${journal.latest} (${loaded.how})",
            )
            return PlayJournalKeeper(file, journal, clock).also {
                it.prune()
                if (loaded.rewrite) it.rewrite()
            }
        }

        private class Loaded(
            val epoch: String,
            val highWater: Long,
            val entries: List<TargetPlayEntry>,
            val rewrite: Boolean,
            val how: String,
        )

        private fun load(file: File): Loaded {
            if (!file.exists()) return fresh("no file yet, so a new log starts")
            val text = runCatching { file.readText() }.getOrElse {
                file.keepAsideUnreadable("targets", "the plays journal could not be read")
                return fresh("the file could not be read, kept aside, a new log starts")
            }
            val lines = text.lines()
            val header = lines.firstOrNull()?.let {
                runCatching { TargetsJson.decodeFromString(Header.serializer(), it) }.getOrNull()
            }
            if (header == null) {
                file.keepAsideUnreadable("targets", "the plays journal has no readable header")
                return fresh("the first line was not a header, the file was kept aside, a new log starts")
            }
            var skipped = 0
            val entries = lines.drop(1).filter { it.isNotBlank() }.mapNotNull { row ->
                runCatching { TargetsJson.decodeFromString(TargetPlayEntry.serializer(), row) }.getOrElse {
                    skipped++
                    null
                }
            }
            if (skipped > 0) {
                Diag.warn("targets", "dewidebug plays journal: $skipped unreadable line(s) in ${file.name} skipped")
            }
            val torn = !text.endsWith('\n')
            val ending = if (torn) ", no newline at the end" else ""
            return Loaded(
                header.epoch,
                header.highWater,
                entries,
                rewrite = skipped > 0 || torn,
                how = "read from the file, $skipped line(s) skipped$ending",
            )
        }

        private fun fresh(how: String) =
            Loaded(UUID.randomUUID().toString(), 0L, emptyList(), rewrite = true, how = how)
    }
}
