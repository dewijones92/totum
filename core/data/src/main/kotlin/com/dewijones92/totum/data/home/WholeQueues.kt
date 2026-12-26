package com.dewijones92.totum.data.home

import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.data.targets.QueueChangeTrust
import com.dewijones92.totum.data.targets.RestoredTargets
import com.dewijones92.totum.data.targets.TargetControl
import com.dewijones92.totum.data.targets.TargetQueueRequest
import com.dewijones92.totum.data.targets.TargetRevisions
import com.dewijones92.totum.data.targets.TargetState
import com.dewijones92.totum.data.targets.TargetsAnswer
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * The devices with their whole lists, whatever the Pi left out of an answer because the phone holds it.
 * A change that does not add up is followed by one read in full, and never by a second.
 * The callers are on the main thread, and a list can have thousands of rows, so a list is made on [working].
 */
public class WholeQueues(
    private val pi: TargetsApi,
    private val working: CoroutineDispatcher = Dispatchers.Default,
) : TargetsApi by pi {
    private val trust = QueueChangeTrust()
    private val tally = Tally()

    override suspend fun targets(held: List<TargetState>): HomeAnswer<TargetsAnswer> {
        val first = pi.targets(held.map(trust::asking))
        if (first !is HomeAnswer.Ok) return first
        val restored = restore(first.value.targets, held)
        val again = if (restored.wrong.isEmpty()) {
            null
        } else {
            val others = restored.states.filterNot { it.target.id in restored.wrong }
            (pi.targets(others.map(trust::asking)) as? HomeAnswer.Ok)
                ?.let { it.value.copy(targets = restore(it.value.targets, restored.states).states) }
        }
        return HomeAnswer.Ok(again ?: first.value.copy(targets = restored.states))
    }

    override suspend fun queue(
        id: String,
        request: TargetQueueRequest,
        held: TargetState?,
    ): HomeAnswer<TargetState> = whole(id, held) { pi.queue(id, request, it) }

    override suspend fun control(
        id: String,
        control: TargetControl,
        held: TargetState?,
    ): HomeAnswer<TargetState> = whole(id, held) { pi.control(id, control, it) }

    private suspend fun whole(
        id: String,
        held: TargetState?,
        ask: suspend (TargetState?) -> HomeAnswer<TargetState>,
    ): HomeAnswer<TargetState> {
        val answer = ask(held?.let(trust::asking))
        if (answer !is HomeAnswer.Ok) return answer
        val restored = restore(listOf(answer.value), listOfNotNull(held))
        if (restored.wrong.isEmpty()) return HomeAnswer.Ok(restored.states.firstOrNull() ?: answer.value)
        val read = (pi.targets() as? HomeAnswer.Ok)?.value?.targets?.firstOrNull { it.target.id == id }
        return read?.let { HomeAnswer.Ok(it) } ?: HomeAnswer.No(HomePiCall.DID_NOT_ANSWER, unreachable = true)
    }

    private suspend fun restore(read: List<TargetState>, held: List<TargetState>): RestoredTargets {
        val restored = if (read.any { it.change != null }) {
            withContext(working) { TargetRevisions.restore(read, held) }
        } else {
            TargetRevisions.restore(read, held)
        }
        read.filter { it.change != null }.forEach { state ->
            val id = state.target.id
            if (id in restored.wrong) wrong(state, held.firstOrNull { it.target.id == id }) else trust.addedUp(id)
        }
        tally.note(read, restored, held)
        return restored
    }

    private fun wrong(state: TargetState, held: TargetState?) {
        val stops = trust.wrong(state.target.id)
        Diag.warn(
            "targets",
            "dewidebug ${state.target.id}: the change the Pi sent does not make the list it has, so the list is read " +
                "in full [since=${state.change?.since} held=${held?.revision} heldRows=${held?.entries?.size} " +
                "to=${state.revision} rowsMeant=${state.change?.count} rowsSent=${state.change?.rowsSent}]" +
                if (stops) "; twice in a row, so no more changes are asked for until the app starts again" else "",
        )
    }

    private class Tally {
        private var withoutEntries = 0
        private var changed = 0
        private var rowsNotDownloaded = 0

        @Synchronized
        fun note(read: List<TargetState>, restored: RestoredTargets, held: List<TargetState>) {
            if (restored.keptHeld.isNotEmpty()) {
                Diag.log(
                    "targets",
                    "dewidebug targets: the Pi said the entries of ${restored.keptHeld} were unchanged but named a " +
                        "revision this phone does not hold, so what it holds stays and the next read asks again",
                )
            }
            val rowsHeld = held.associate { it.target.id to it.entries.size }
            val unchanged = read.filter { it.entriesUnchanged }
            val changes = read.filter { it.target.id !in restored.wrong }.mapNotNull { it.change }
            if (unchanged.isEmpty() && changes.isEmpty()) return
            withoutEntries += unchanged.size
            changed += changes.size
            rowsNotDownloaded += unchanged.sumOf { rowsHeld[it.target.id] ?: 0 } +
                changes.sumOf { it.count - it.rowsSent }
            val answers = withoutEntries + changed
            if (answers == unchanged.size + changes.size || answers % LOG_EVERY == 0) {
                Diag.log(
                    "targets",
                    "dewidebug targets: $withoutEntries answer(s) so far for a deck that was unchanged and $changed " +
                        "with only what changed, $rowsNotDownloaded entries not downloaded in all",
                )
            }
        }
    }

    private companion object {
        const val LOG_EVERY = 30
    }
}
