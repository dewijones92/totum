package com.dewijones92.totum.cli.serve.targets

import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.data.targets.TargetState

internal class TargetReadTally(private val what: String = "GET /targets", private val every: Int = LOG_EVERY) {
    private var reads = 0
    private var readsNamingRevisions = 0
    private var revisionsNotUnderstood = 0
    private var decksWithoutEntries = 0
    private var entriesNotSentAgain = 0
    private var decksChanged = 0
    private var decksInFull = 0
    private var entriesSent = 0
    private var bytes = 0L

    @Synchronized
    fun note(asked: Int, understood: Int, held: List<TargetState>, answered: List<TargetState>, bytesSent: Int) {
        reads++
        if (asked > 0) readsNamingRevisions++
        revisionsNotUnderstood += asked - understood
        held.zip(answered).forEach { (whole, sent) ->
            val change = sent.change
            val rowsSent = change?.rowsSent ?: sent.entries.size
            when {
                sent.entriesUnchanged -> decksWithoutEntries++
                change != null -> decksChanged++
                else -> decksInFull++
            }
            entriesSent += rowsSent
            entriesNotSentAgain += whole.entries.size - rowsSent
        }
        bytes += bytesSent
        if (reads == 1 || reads % every == 0) report()
    }

    private fun report() {
        Diag.log(
            "targets",
            "dewidebug $what: $reads read(s) so far, $readsNamingRevisions of them named revisions the phone " +
                "holds ($revisionsNotUnderstood revision(s) not understood); decks answered without entries: " +
                "$decksWithoutEntries, with only what changed: $decksChanged, in full: $decksInFull " +
                "($entriesSent entries sent, $entriesNotSentAgain not sent again); $bytes bytes of answer sent in all",
        )
    }

    private companion object {
        const val LOG_EVERY = 30
    }
}
