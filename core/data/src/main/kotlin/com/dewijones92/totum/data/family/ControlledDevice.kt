package com.dewijones92.totum.data.family

import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.data.backup.toBackup
import com.dewijones92.totum.data.backup.toPlayable
import com.dewijones92.totum.data.queue.QueueEdit
import com.dewijones92.totum.data.queue.QueueGroup
import com.dewijones92.totum.data.queue.QueueSnapshot
import com.dewijones92.totum.data.queue.refusal
import com.dewijones92.totum.data.targets.QueueMode
import com.dewijones92.totum.data.targets.TargetAction
import com.dewijones92.totum.data.targets.TargetControl
import com.dewijones92.totum.data.targets.TargetQueueRequest
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.PlayHandle
import com.dewijones92.totum.domain.PlayableItem
import com.dewijones92.totum.domain.RepeatMode
import com.dewijones92.totum.domain.isOnThisPhone
import com.dewijones92.totum.domain.isStill
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** What a device plays, as far as whoever controls it needs to know. */
public data class ControlledNow(
    val queue: QueueSnapshot,
    val playing: Boolean = false,
    val starting: Boolean = false,
    val positionMs: Long = 0,
    val durationMs: Long? = null,
    val live: Boolean = false,
    val repeat: RepeatMode = RepeatMode.OFF,
    /** The TV or speaker that this device plays through, by its name. */
    val through: String? = null,
    val gameOpen: Boolean = false,
    /** The home server's device that new plays here go to, by its id. That one has a queue of its own. */
    val sendsTo: String? = null,
) {
    /** A game does not mind what another room hears, and whoever is in it does mind a sound over it. */
    public val soundWaits: Boolean get() = gameOpen && through == null
}

/** The device's own queue and player. Nothing here unlocks it, opens a page or leaves one. */
public interface ControlledPlayer {
    /** What was told to play and does not yet. [now] says that it is starting, so whoever asked waits for more. */
    public val asked: StateFlow<MediaItemId?> get() = NOTHING_ASKED

    public fun now(): ControlledNow

    public fun change(edit: QueueEdit)

    /** Never starts anything. */
    public fun add(items: List<PlayableItem>, group: QueueGroup?, next: Boolean)

    public fun start(items: List<PlayableItem>, group: QueueGroup?, startAt: MediaItemId, atMs: Long?)

    public fun jumpTo(id: MediaItemId)

    public fun goOn()

    public fun pause()

    public fun next()

    public fun previous()

    public fun seekTo(positionMs: Long)
}

private val NOTHING_ASKED = MutableStateFlow<MediaItemId?>(null).asStateFlow()

/** What came of sending something here. [items] is how many came: what cannot play here does not. */
public data class Arrived(val outcome: FamilyOutcome, val items: Int)

/** Does what a phone asks of this device, by the rules of ADR 344. */
public class ControlledDevice(private val player: ControlledPlayer) {
    /** With the files only this device has, which the phone that puts one back was never told. */
    private val removed = LinkedHashMap<String, PlayableItem>()

    internal val asked: StateFlow<MediaItemId?> get() = player.asked

    public fun now(): ControlledNow = player.now()

    public fun carryOut(control: TargetControl): FamilyOutcome {
        val now = player.now()
        val outcome = when (control.action) {
            TargetAction.PLAY -> starting(now) { player.goOn() }
            TargetAction.PAUSE, TargetAction.STOP -> done { player.pause() }
            TargetAction.NEXT -> starting(now) { player.next() }
            TargetAction.PREVIOUS -> starting(now) { player.previous() }
            TargetAction.JUMP -> jump(now, control)
            TargetAction.SEEK -> seek(now, control)
            TargetAction.REMOVE -> remove(now, control)
            TargetAction.EDIT,
            TargetAction.PLACE_IN_ORDER,
            TargetAction.RESTORE_ORDER,
            TargetAction.PLACE_CURRENT_AFTER,
            -> change(now, control)
            TargetAction.VOLUME,
            TargetAction.SOUND,
            TargetAction.REPEAT,
            TargetAction.WAKE,
            TargetAction.SLEEP,
            TargetAction.SWITCH_OFF,
            TargetAction.CAPTIONS,
            TargetAction.UNDO,
            -> FamilyOutcome.NOT_FROM_AFAR
        }
        Diag.log(
            TAG,
            "dewidebug from afar: ${control.action} ${control.edit?.summary.orEmpty()} -> $outcome " +
                "[playing=${now.playing} at=${now.queue.currentIndex} of ${now.queue.entries.size} " +
                "through=${now.through != null} game=${now.gameOpen}]",
        )
        return outcome
    }

    public fun carryOut(request: TargetQueueRequest): Arrived {
        val now = player.now()
        val here = now.queue.entries.map { it.item }.filter { it.isAFileHere }.associateBy { it.item.id.value }
        val items = request.items.mapNotNull { here[it.itemId] ?: it.toPlayable()?.fromElsewhere() }
            .distinctBy { it.item.id }
        val asked = if (request.shuffle) items.shuffled() else items
        val starts = request.mode == QueueMode.PLAY || request.mode == QueueMode.REPLACE
        val outcome = when {
            asked.isEmpty() -> FamilyOutcome.NOTHING_PLAYABLE
            starts && !now.soundWaits -> done {
                val first = asked.firstOrNull { it.item.id.value == request.startItemId } ?: asked.first()
                player.start(asked, request.group, first.item.id, request.startAtMs)
            }
            else -> {
                player.add(asked, request.group, next = request.mode != QueueMode.END)
                if (starts) FamilyOutcome.WAITS_FOR_THE_GAME else FamilyOutcome.DONE
            }
        }
        Diag.log(
            TAG,
            "dewidebug from afar: ${request.mode} of ${request.items.size}, ${asked.size} of them playable here " +
                "-> $outcome [playing=${now.playing} queue=${now.queue.entries.size} game=${now.gameOpen}]",
        )
        return Arrived(outcome, asked.size)
    }

    private fun change(now: ControlledNow, control: TargetControl): FamilyOutcome {
        val ids = control.itemIds.orEmpty()
        val edit = when (control.action) {
            TargetAction.PLACE_IN_ORDER -> QueueEdit.InOrder(ids)
            TargetAction.RESTORE_ORDER -> QueueEdit.SetOrder(ids)
            TargetAction.PLACE_CURRENT_AFTER -> control.itemId?.let { QueueEdit.CurrentAfter(it) }
            else -> control.edit
        }
        return if (edit == null) FamilyOutcome.NOT_FROM_AFAR else edit(now, edit, control.playingId)
    }

    private fun jump(now: ControlledNow, control: TargetControl): FamilyOutcome {
        val wanted = control.itemId ?: control.index?.let { now.queue.entries.getOrNull(it)?.item?.item?.id?.value }
        val id = wanted?.takeIf { it in now.ids() } ?: return FamilyOutcome.STALE
        if (now.soundWaits) return waitsNext(now, id)
        return done { player.jumpTo(MediaItemId(id)) }
    }

    private fun seek(now: ControlledNow, control: TargetControl): FamilyOutcome {
        val to = control.positionMs ?: return FamilyOutcome.NOT_FROM_AFAR
        val playing = now.queue.current?.item?.item?.id?.value
        if (control.itemId != null && control.itemId != playing) return FamilyOutcome.STALE
        return done { player.seekTo(to.coerceAtLeast(0)) }
    }

    private fun remove(now: ControlledNow, control: TargetControl): FamilyOutcome {
        val ids = control.itemIds
            ?: control.itemId?.let(::listOf)
            ?: control.index?.let { now.queue.entries.getOrNull(it)?.item?.item?.id?.value }?.let(::listOf)
            ?: return FamilyOutcome.STALE
        return edit(now, QueueEdit.Remove(ids), null)
    }

    private fun edit(now: ControlledNow, edit: QueueEdit, playingId: String?): FamilyOutcome {
        val refusal = edit.refusal(playingId, now.queue)
        return when {
            refusal != null -> {
                Diag.warn(TAG, "dewidebug from afar: ${edit.summary} refused: $refusal")
                FamilyOutcome.STALE
            }
            now.soundWaits && edit is QueueEdit.PlayInstead -> waitsNext(now, edit.id)
            now.soundWaits && edit.startsAnItem -> FamilyOutcome.NOT_DURING_A_GAME
            else -> asKnownHere(now, edit)?.let { done { player.change(it) } } ?: FamilyOutcome.NOTHING_PLAYABLE
        }
    }

    /** Null for an item to put back that means nothing here any more. */
    private fun asKnownHere(now: ControlledNow, edit: QueueEdit): QueueEdit? {
        if (edit is QueueEdit.PutBack) {
            val item = removed.remove(edit.item.itemId) ?: edit.item.toPlayable()?.fromElsewhere() ?: return null
            return edit.copy(item = item.toBackup())
        }
        val gone = (edit as? QueueEdit.Remove)?.ids?.toSet() ?: return edit
        now.queue.entries.map { it.item }.filter { it.item.id.value in gone }.forEach { removed[it.item.id.value] = it }
        while (removed.size > MOST_REMOVED) removed.remove(removed.keys.first())
        return edit
    }

    private fun waitsNext(now: ControlledNow, id: String): FamilyOutcome {
        val current = now.queue.current?.item?.item?.id?.value
        when (current) {
            id -> return FamilyOutcome.NOT_DURING_A_GAME
            null -> player.change(QueueEdit.MoveToEdge(listOf(id), top = true))
            else -> player.change(QueueEdit.Move(id, current, after = true))
        }
        return FamilyOutcome.WAITS_FOR_THE_GAME
    }

    private fun starting(now: ControlledNow, act: () -> Unit): FamilyOutcome =
        if (now.soundWaits) FamilyOutcome.NOT_DURING_A_GAME else done(act)

    private fun done(act: () -> Unit): FamilyOutcome {
        act()
        return FamilyOutcome.DONE
    }

    private fun ControlledNow.ids(): Set<String> = queue.entries.mapTo(HashSet()) { it.item.item.id.value }

    private companion object {
        const val TAG = "family"
        const val MOST_REMOVED = 50
    }
}

internal val PlayableItem.isAFileHere: Boolean
    get() = when (val handle = handle) {
        is PlayHandle.LocalVideo -> true
        is PlayHandle.Podcast -> handle.localPath != null
        is PlayHandle.Video, is PlayHandle.External, is PlayHandle.Karaoke -> false
    }

/** A path means nothing on another device, and a file only this one has is said to be that. */
internal fun PlayableItem.forElsewhere(): PlayableItem = when (val handle = handle) {
    is PlayHandle.LocalVideo -> copy(handle = PlayHandle.LocalVideo(""))
    is PlayHandle.Podcast -> if (handle.localPath == null) this else copy(handle = handle.copy(localPath = null))
    is PlayHandle.Video, is PlayHandle.External, is PlayHandle.Karaoke -> this
}

/**
 * A path on the phone that sent it leads nowhere here, or to another file. Null when nothing else is left, and for a
 * photo, which no queue of ours can show.
 */
internal fun PlayableItem.fromElsewhere(): PlayableItem? {
    if (isStill) return null
    return when (val handle = handle) {
        is PlayHandle.LocalVideo, is PlayHandle.External -> null
        is PlayHandle.Podcast -> {
            val address = handle.audioUrl ?: item.mediaUrl
            if (item.isOnThisPhone && address == null) null else copy(handle = handle.copy(localPath = null))
        }
        is PlayHandle.Video, is PlayHandle.Karaoke -> this
    }
}
