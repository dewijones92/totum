package com.dewijones92.totum.cli.serve.targets

import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.data.targets.TargetLook
import com.dewijones92.totum.data.targets.TargetPlayBegan
import com.dewijones92.totum.data.targets.TargetPlayEntry
import com.dewijones92.totum.data.targets.TargetPlayJournal
import com.dewijones92.totum.data.targets.TargetPlayTracker
import com.dewijones92.totum.data.targets.TargetPlaysAnswer
import com.dewijones92.totum.data.targets.TargetPlaysNoted
import java.io.File

internal class PlayJournalKeeper private constructor(
    private val log: EpochLog<TargetPlayEntry>,
    private val journal: TargetPlayJournal,
    private val clock: () -> Long,
) {
    private val tracker = TargetPlayTracker("pi")
    private var quietAnswers = 0
    private var looksNoted = 0L

    fun noteWholeLook(why: String, look: () -> List<TargetLook>) =
        newestOnly(why, look) { tracker.noteWholeLook(it, why) }

    fun noteOne(why: String, look: () -> TargetLook) = newestOnly(why, look) { tracker.noteOne(it) }

    /**
     * The Pi's own look and a request of a phone can meet. [look] asks the players, so it runs outside the lock, and
     * what was noted meanwhile is newer than what it saw. Noted after that, it would count both items a second time.
     */
    private fun <T> newestOnly(why: String, look: () -> T, note: (T) -> TargetPlaysNoted) {
        repeat(LOOKS_AT_MOST) {
            val before = synchronized(this) { looksNoted }
            val seen = look()
            synchronized(this) {
                if (looksNoted == before) {
                    looksNoted++
                    return append(note(seen).began, why)
                }
            }
        }
        Diag.log("targets", "dewidebug plays journal: overtaken $LOOKS_AT_MOST times ($why); left to the next look")
    }

    private fun append(began: List<TargetPlayBegan>, why: String) {
        if (began.isEmpty()) return
        val added = journal.append(began)
        log.append(added, orElse = ::rewrite)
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

    private fun rewrite() = log.rewrite(journal.epoch, journal.latest, journal.all())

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
        private const val LOOKS_AT_MOST = 3

        fun open(file: File, clock: () -> Long = System::currentTimeMillis): PlayJournalKeeper {
            val log = EpochLog(file, TargetPlayEntry.serializer(), "plays journal", ownerOnly = true)
            val loaded = log.open()
            val journal = TargetPlayJournal(
                loaded.epoch,
                loaded.highWater + 1,
                loaded.rows,
                clock,
            )
            Diag.log(
                "targets",
                "dewidebug plays journal: opened ${file.name}: epoch ${journal.epoch}, ${journal.size} play(s), " +
                    "latest #${journal.latest} (${loaded.how})",
            )
            return PlayJournalKeeper(log, journal, clock).also {
                it.prune()
                if (loaded.rewrite) it.rewrite()
            }
        }
    }
}
