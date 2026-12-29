package com.dewijones92.totum.queue

import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.data.queue.QueueEntry
import com.dewijones92.totum.data.queue.QueueGroup
import com.dewijones92.totum.domain.Listening
import com.dewijones92.totum.domain.PlayReason
import com.dewijones92.totum.domain.toldTitle
import com.dewijones92.totum.domain.word

internal const val FORWARD = 1
internal const val BACKWARD = -1

internal suspend fun PlaybackQueue.step(direction: Int, keepTo: Listening? = null, landOn: Int = 1): Boolean =
    whileFindingAnother { findAndPlay(direction, keepTo, landOn) }

private suspend fun PlaybackQueue.findAndPlay(direction: Int, keepTo: Listening?, landOn: Int): Boolean {
    awaitLoad(if (direction == FORWARD) "play-next-in-queue" else "play-previous-in-queue")
    val snapshot = state.value
    val playingId = nowPlaying.value?.item?.id
    val from = advanceFrom(snapshot, playingId)
    val way = if (direction == FORWARD) "after" else "before"
    var index = from + direction
    if (index !in snapshot.entries.indices) {
        Diag.log("queue", "nothing $way ${playingId?.value ?: "cursor $from"} of ${snapshot.entries.size}")
        return false
    }
    var passedOver = 0
    var stillToPass = landOn - 1
    val finished = mutableListOf<String>()
    val walk = Walk()
    while (index in state.value.entries.indices) {
        val entry = state.value.entries[index]
        val title = entry.item.item.toldTitle.take(STEP_TITLE_CHARS)
        // Never advance onto the thing already playing. Belt and braces alongside the index
        // fix above: it also covers a duplicate that predates the de-duplication work.
        if (entry.item.item.id == playingId) {
            Diag.log("queue", "skipping index $index \"$title\" — it is what just played")
        } else if (!keepTo.admits(entry.item)) {
            passedOver++
        } else if (direction == FORWARD && passOver(entry.item) != null) {
            finished += "${entry.item.item.toldTitle.take(STEP_TITLE_CHARS)} (${passOver(entry.item)})"
        } else if (stillToPass > 0) {
            stillToPass--
            Diag.log("queue", "skipping past index $index \"$title\" without starting it; $stillToPass more to pass")
        } else if (starts(index, entry, direction, walk)) {
            val cursorNow = state.value.currentIndex
            if (cursorNow != index) {
                Diag.log(
                    "queue",
                    "index $index \"$title\" was skipped past while it started; the cursor is on $cursorNow now",
                )
                return true
            }
            // The SUCCESS says what it advanced to, not just that it did. Only the refusals
            // said anything, so a report of a queue advancing wrongly showed "advance=true"
            // and nothing about which of sixty items it had landed on.
            Diag.log(
                "queue",
                "${verbFor(direction)} from index $from to $index of ${state.value.entries.size} — \"$title\"" +
                    passedOverNote(passedOver, keepTo) + finishedNote(finished) +
                    leavesGroupNote(snapshot.entries.getOrNull(from)?.group, entry.group),
            )
            return true
        }
        index += direction
    }
    Diag.log(
        "queue",
        "nothing playable $way index $from" +
            (if (passedOver > 0) " in ${keepTo?.word} ($passedOver ${keepTo?.other?.word} left queued)" else "") +
            finishedNote(finished),
    )
    return false
}

/** What is remembered while a step looks for an item that plays. */
private class Walk(var youTubeGaveNothing: Boolean = false)

/**
 * Starts the entry at [index], if it plays. While YouTube asks to wait, one item that it gives nothing for is enough:
 * the ones after it are left alone, unless they play without asking.
 */
private suspend fun PlaybackQueue.starts(index: Int, entry: QueueEntry, direction: Int, walk: Walk): Boolean {
    val title = entry.item.item.toldTitle.take(STEP_TITLE_CHARS)
    if (walk.youTubeGaveNothing && youTubeAsksToWait() && asksYouTubeFor(entry.item)) {
        Diag.warn(
            "queue",
            "dewidebug index $index \"$title\" is not asked for: YouTube asks to wait, and gave nothing for " +
                "one before it",
        )
        return false
    }
    if (playAt(index, rollBackOnRefusal = true, reason = entry.arrived(direction))) return true
    if (youTubeAsksToWait() && asksYouTubeFor(entry.item)) walk.youTubeGaveNothing = true
    // An item the player would not start. Silent before, so "nothing playable after
    // index 3" with a full queue gave no clue WHICH items were refused.
    val way = if (direction == FORWARD) "after" else "before"
    Diag.warn("queue", "index $index \"$title\" would not play; trying the one $way it")
    return false
}

private fun QueueEntry.arrived(direction: Int): PlayReason =
    if (direction == FORWARD) arrivedNext() else wentBackTo()

private fun verbFor(direction: Int): String = if (direction == FORWARD) "advanced" else "went back"

private fun passedOverNote(passedOver: Int, keepTo: Listening?): String =
    if (passedOver > 0) " (passed over $passedOver ${keepTo?.other?.word} to stay in ${keepTo?.word})" else ""

private fun leavesGroupNote(from: QueueGroup?, to: QueueGroup?): String =
    if (from?.id == to?.id) "" else " — leaves \"${from?.title ?: "no group"}\" for \"${to?.title ?: "no group"}\""

private fun finishedNote(finished: List<String>): String =
    if (finished.isEmpty()) {
        ""
    } else {
        " (passed over ${finished.size} finished: ${finished.take(
            LISTED_FINISHED
        ).joinToString(" | ")})"
    }

private const val STEP_TITLE_CHARS = 60
private const val LISTED_FINISHED = 3
