package com.dewijones92.totum.data.queue

import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.domain.MediaItemId

public class InOrderPlacement internal constructor(
    public val snapshot: QueueSnapshot,
    public val placed: List<MediaItemId>,
)

/**
 * The one "put these in order" rule (ADR 232). Puts the numbered [ids], in the order given, straight after the
 * queue's place: the item that is playing, or the remembered place after a peek, or the very top when there is
 * neither. The place entry is never moved, so it keeps playing where it is; every other entry keeps its relative
 * order behind the numbered ones. An id that is no longer queued, a repeated id and the place's own id are left
 * out and named in the log line. A queue holds each id once, so nothing is dropped or duplicated by the move.
 *
 * The phone's queue and a device's queue (the Pi deck) both apply it, so the two cannot drift.
 */
public fun QueueSnapshot.placingInOrder(ids: List<MediaItemId>, queueName: String): InOrderPlacement {
    val firstAt = HashMap<MediaItemId, Int>()
    entries.forEachIndexed { index, entry -> firstAt.putIfAbsent(entry.item.item.id, index) }
    val place = placeId
    val seen = HashSet<MediaItemId>()
    val left = ArrayList<String>()
    val chosen = ArrayList<Int>()
    ids.forEach { id ->
        val at = firstAt[id]
        when {
            !seen.add(id) -> left += "${id.value} (numbered twice)"
            at == null -> left += "${id.value} (no longer in the queue)"
            id == place -> left += "${id.value} (the place itself, which stays where it is)"
            else -> chosen += at
        }
    }
    if (chosen.isEmpty()) {
        logPlacedInOrder(queueName, ids.size, emptyList(), this, left)
        return InOrderPlacement(this, emptyList())
    }
    val moving = chosen.toSet()
    val rest = entries.filterIndexed { index, _ -> index !in moving }
    val head = place?.let { id -> rest.indexOfFirst { it.item.item.id == id } + 1 } ?: 0
    val reordered = rest.take(head) + chosen.map { entries[it] } + rest.drop(head)
    val playing = current
    val result = copy(
        entries = reordered,
        currentIndex = playing?.let { p -> reordered.indexOfFirst { it === p } } ?: currentIndex,
        nextStack = null,
    )
    val placed = chosen.map { entries[it].item.item.id }
    logPlacedInOrder(queueName, ids.size, placed, this, left, firstAt, result)
    return InOrderPlacement(result, placed)
}

/**
 * Puts the queue back in the order [ids] names, for the Undo of [placingInOrder] on a device, whose phone holds the
 * previous order as ids. Entries the list does not name (added since) follow in their present order; ids no longer
 * queued are skipped. The playing entry is followed by identity, so it keeps playing.
 */
public fun QueueSnapshot.restoringOrder(ids: List<MediaItemId>, queueName: String): QueueSnapshot {
    val rank = HashMap<MediaItemId, Int>()
    ids.forEachIndexed { index, id -> rank.putIfAbsent(id, index) }
    val named = entries.filter { it.item.item.id in rank }.sortedBy { rank.getValue(it.item.item.id) }
    val unnamed = entries.filter { it.item.item.id !in rank }
    val reordered = named + unnamed
    val playing = current
    Diag.log(
        "queue",
        "dewidebug put in order undone on $queueName: ${reordered.size} item(s) back in the order the phone held " +
            "[named=${named.size} addedSince=${unnamed.size} askedFor=${ids.size} " +
            "playing=${playing?.item?.item?.id?.value ?: "-"}]",
    )
    return copy(
        entries = reordered,
        currentIndex = playing?.let { p -> reordered.indexOfFirst { it === p } } ?: currentIndex,
    )
}

private fun logPlacedInOrder(
    queueName: String,
    numbered: Int,
    placed: List<MediaItemId>,
    before: QueueSnapshot,
    left: List<String>,
    oldAt: Map<MediaItemId, Int> = emptyMap(),
    after: QueueSnapshot = before,
) {
    val where = when {
        before.currentIndex >= 0 -> "after the playing item ${before.placeId?.value}"
        before.placeId != null -> "after the remembered place ${before.placeId?.value}"
        else -> "at the top"
    }
    val first = placed.take(LOGGED_IN_ORDER)
    Diag.log(
        "queue",
        "dewidebug put in order on $queueName: placed ${placed.size} of $numbered numbered, $where " +
            "[newFirst=${first.joinToString { it.value }} " +
            "oldPositions=${first.joinToString { "${it.value}=#${oldAt[it]}" }} " +
            "left=${left.size}${if (left.isEmpty()) "" else " " + left.joinToString("; ")} " +
            "size=${after.entries.size} cursor=#${after.currentIndex} " +
            "${if (placed.isEmpty()) "nothing changed" else "the play-next chain is cleared"}]",
    )
}

private const val LOGGED_IN_ORDER = 8
