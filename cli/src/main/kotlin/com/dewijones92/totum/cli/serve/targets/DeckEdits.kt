package com.dewijones92.totum.cli.serve.targets

import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.data.queue.QueueEdit
import com.dewijones92.totum.data.queue.QueueSnapshot

internal class DeckEdits(private val deckId: String) {
    private class UndoPoint(val what: String, val before: QueueSnapshot, val placeMs: Long, val revision: Long)

    class Undone(val queue: QueueSnapshot, val placeMs: Long?)

    private var undoPoint: UndoPoint? = null

    fun refusal(edit: QueueEdit, playingId: String?, queue: QueueSnapshot): String? {
        val playingNow = queue.current?.item?.item?.id?.value
        return if (edit.needsTheSamePlaying && playingId != null && playingId != playingNow) {
            "the phone saw $playingId playing but ${playingNow ?: "nothing"} is"
        } else {
            null
        }
    }

    fun remember(edit: QueueEdit, before: QueueSnapshot, placeMs: Long, revision: Long) {
        undoPoint = UndoPoint(edit.summary, before, placeMs, revision)
    }

    fun undoing(asked: Long?, revisionNow: Long, queue: QueueSnapshot, startComing: Boolean): Undone? {
        val point = undoPoint
        if (point == null || asked != point.revision || revisionNow != point.revision) {
            Diag.warn(
                "targets",
                "dewidebug $deckId: undo refused, the queue changed since that edit or there is none to undo " +
                    "[asked=$asked now=$revisionNow undoable=${point?.revision} what=${point?.what}]",
            )
            return null
        }
        undoPoint = null
        val before = point.before
        val playing = queue.current?.item?.item?.id
        val restsAgain = playing == null && !startComing
        val at = when {
            playing != null -> before.entries.indexOfFirst { it.item.item.id == playing }
            restsAgain -> before.currentIndex
            else -> QueueSnapshot.NOTHING_PLAYING
        }
        Diag.log(
            "targets",
            "dewidebug $deckId: undid \"${point.what}\" [size ${queue.entries.size} -> ${before.entries.size} " +
                "playing=${playing?.value} at=$at restsAgain=$restsAgain startComing=$startComing]",
        )
        return Undone(before.copy(currentIndex = at), point.placeMs.takeIf { restsAgain })
    }
}

internal sealed interface AfterEdit {
    data class Start(val index: Int) : AfterEdit
    data class MoveOn(val index: Int) : AfterEdit
    data class Stop(val why: String) : AfterEdit
    data object Unload : AfterEdit
    data class CarryOn(val why: String) : AfterEdit
}

internal class DeckMoment(val playing: Boolean, val startComing: Boolean, val stopIfCurrent: Boolean)

internal fun afterEdit(edit: QueueEdit?, before: QueueSnapshot, after: QueueSnapshot, now: DeckMoment): AfterEdit {
    val starting = edit?.starts(after)?.let { id -> after.entries.indexOfFirst { it.item.item.id == id } } ?: -1
    val currentLeft = before.current != null && after.current == null
    return when {
        edit is QueueEdit.Clear -> AfterEdit.Stop("the queue was cleared")
        starting >= 0 -> AfterEdit.Start(starting)
        !currentLeft -> AfterEdit.CarryOn("what is playing is still queued, or nothing was")
        now.stopIfCurrent && now.playing -> AfterEdit.Stop("the sent item was withdrawn")
        now.startComing -> AfterEdit.CarryOn("another item is already on its way to playing")
        now.playing -> AfterEdit.MoveOn(after.place + 1)
        else -> AfterEdit.Unload
    }
}
