package com.dewijones92.totum.targets

import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.data.targets.TargetState

internal class RequestOrder {
    private var issued = 0L
    private var wholeApplied = 0L
    private val appliedFor = HashMap<String, Long>()

    @Synchronized
    fun issue(): Long = ++issued

    fun admitsRead(seq: Long, why: String, ok: Boolean): Boolean {
        val admitted = admitsWholeRead(seq)
        if (!admitted) {
            Diag.log(
                "targets",
                "dewidebug read #$seq ($why) answered after a newer read had already been applied, so it is " +
                    "dropped, not shown [ok=$ok, counted as neither a failure nor a success]",
            )
        }
        return admitted
    }

    fun admitsAnswer(state: TargetState, seq: Long): Boolean {
        val admitted = admitsFor(state.target.id, seq)
        if (!admitted) {
            Diag.log(
                "targets",
                "dewidebug ${state.target.id}: an answer to request #$seq arrived after a newer one for it had " +
                    "already been applied, so it is not shown [answer said playing=${state.playing} " +
                    "starting=${state.starting} at=${state.at}]",
            )
        }
        return admitted
    }

    fun newestOnly(read: List<TargetState>, shown: List<TargetState>, seq: Long, why: String): List<TargetState> {
        val held = shown.associateBy { it.target.id }
        return read.map { fresh ->
            val id = fresh.target.id
            val kept = held[id]
            if (admitsFor(id, seq) || kept == null) {
                fresh
            } else {
                Diag.log(
                    "targets",
                    "dewidebug read #$seq ($why): keeping $id as it is, an answer to a request sent after this read " +
                        "was sent has already been applied [kept playing=${kept.playing} starting=${kept.starting} " +
                        "at=${kept.at}, this read said playing=${fresh.playing} starting=${fresh.starting} " +
                        "at=${fresh.at}]",
                )
                kept
            }
        }
    }

    @Synchronized
    private fun admitsWholeRead(seq: Long): Boolean {
        if (seq < wholeApplied) return false
        wholeApplied = seq
        return true
    }

    @Synchronized
    private fun admitsFor(targetId: String, seq: Long): Boolean {
        if ((appliedFor[targetId] ?: 0L) > seq) return false
        appliedFor[targetId] = seq
        return true
    }
}
