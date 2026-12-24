package com.dewijones92.totum.cli.serve.targets

import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.data.targets.TargetState

internal class TargetReadTally(private val what: String = "GET /targets", private val every: Int = LOG_EVERY) {
    private var reads = 0
    private var readsNamingRevisions = 0
    private var revisionsNotUnderstood = 0
    private var decksWithoutEntries = 0
    private var entriesNotSentAgain = 0
    private var decksInFull = 0
    private var entriesSent = 0
    private var bytes = 0L

    @Synchronized
    fun note(asked: Int, understood: Int, held: List<TargetState>, answered: List<TargetState>, bytesSent: Int) {
        reads++
        if (asked > 0) readsNamingRevisions++
        revisionsNotUnderstood += asked - understood
        held.zip(answered).forEach { (whole, sent) ->
            if (sent.entriesUnchanged) {
                decksWithoutEntries++
                entriesNotSentAgain += whole.entries.size
            } else {
                decksInFull++
                entriesSent += sent.entries.size
            }
        }
        bytes += bytesSent
        if (reads == 1 || reads % every == 0) report()
    }

    private fun report() {
        Diag.log(
            "targets",
            "dewidebug $what: $reads read(s) so far, $readsNamingRevisions of them named revisions the phone " +
                "holds ($revisionsNotUnderstood revision(s) not understood); decks answered without entries: " +
                "$decksWithoutEntries ($entriesNotSentAgain entries not sent again), in full: $decksInFull " +
                "($entriesSent entries); $bytes bytes of answer sent in all",
        )
    }

    private companion object {
        const val LOG_EVERY = 30
    }
}
