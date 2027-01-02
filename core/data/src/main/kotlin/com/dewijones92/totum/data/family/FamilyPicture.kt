package com.dewijones92.totum.data.family

import com.dewijones92.totum.data.queue.QueueEntry
import com.dewijones92.totum.data.targets.Target
import com.dewijones92.totum.data.targets.TargetKind
import com.dewijones92.totum.data.targets.TargetState
import com.dewijones92.totum.data.targets.toTarget
import com.dewijones92.totum.data.targets.toTargetEntry
import com.dewijones92.totum.domain.isOnThisPhone
import com.dewijones92.totum.playback.cast.family.FamilyNumbers
import kotlin.math.abs

/** What this device tells of itself, and whether it is worth telling again. */
internal class FamilyPicture(private val me: () -> FamilyId, private val clock: () -> Long) {
    private val run = FamilyNumbers.unasked()
    private var count = 0L
    private var entries: List<QueueEntry>? = null
    private var rows = FamilyRows(0, emptyList())
    private val before = ArrayDeque<FamilyRows>()

    class Shown(val now: FamilyNow, val rows: FamilyRows, val atMs: Long)

    /** The rows that had this revision, while they are remembered. */
    @Synchronized
    fun rowsAt(revision: Long): FamilyRows? = (before + rows).firstOrNull { it.revision == revision }

    @Synchronized
    fun of(now: ControlledNow, over: Boolean = false): Shown {
        if (now.queue.entries !== entries) {
            if (now.queue.entries != entries) {
                val told = now.queue.entries.map { entry ->
                    entry.copy(item = entry.item.forElsewhere()).toTargetEntry()
                        .copy(onlyThere = entry.item.item.isOnThisPhone && entry.item.isAFileHere)
                }
                if (rows.revision > 0) before += rows
                if (before.size > MOST_BEFORE) before.removeFirst()
                rows = FamilyRows(maxOf(System.currentTimeMillis(), rows.revision + 1), told)
            }
            entries = now.queue.entries
        }
        val id = me()
        val state = TargetState(
            Target(id.id, id.name, TargetKind.OWN_DEVICE),
            at = now.queue.currentIndex,
            playing = now.playing,
            positionMs = now.positionMs,
            durationMs = now.durationMs,
            linked = true,
            repeat = now.repeat,
            live = now.live,
            switchedOnByHand = true,
            starting = now.starting,
            nextStack = now.queue.nextStack?.toTarget(),
            anchor = now.queue.anchor?.value,
            revision = rows.revision,
            through = now.through,
            gameOpen = now.gameOpen,
            sendsTo = now.sendsTo,
        )
        return Shown(FamilyNow(state, run, ++count, over), rows, clock())
    }

    companion object {
        /** Whether [now] is more than [before] having gone on playing. */
        fun differs(before: Shown?, now: Shown): Boolean {
            if (before == null || now.now.over != before.now.over) return true
            val was = before.now.state
            if (now.now.state.copy(positionMs = was.positionMs) != was) return true
            val meant = was.positionMs + if (was.playing) now.atMs - before.atMs else 0
            return abs(now.now.state.positionMs - meant) > JUMPED_MS
        }

        /** The same item in the same list, going or not going. */
        fun differsForNobody(before: Shown?, now: Shown): Boolean = before == null ||
            before.now.state.revision != now.now.state.revision ||
            before.now.state.at != now.now.state.at ||
            before.now.over != now.now.over

        private const val MOST_BEFORE = 4
        private const val JUMPED_MS = 2_000L
    }
}
