package com.dewijones92.totum.data.queue

import com.dewijones92.totum.data.backup.BackupItem
import com.dewijones92.totum.data.backup.toPlayable
import com.dewijones92.totum.domain.MediaItemId
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import java.time.Instant
import kotlin.random.Random

@Serializable
public sealed interface QueueEdit {

    public val summary: String

    public val needsTheSamePlaying: Boolean get() = false

    public val startsAnItem: Boolean get() = false

    public fun applyTo(queue: QueueSnapshot, queueName: String): QueueSnapshot

    public fun starts(edited: QueueSnapshot): MediaItemId? = null

    @Serializable
    @SerialName("move")
    public data class Move(val id: String, val beside: String, val after: Boolean) : QueueEdit {
        override val summary: String get() = "move $id ${side(after)} $beside"

        override fun applyTo(queue: QueueSnapshot, queueName: String): QueueSnapshot =
            queue.movingBeside(MediaItemId(beside), after) { it.item.item.id.value == id }
    }

    @Serializable
    @SerialName("move-group")
    public data class MoveGroup(val groupId: String, val beside: String, val after: Boolean) : QueueEdit {
        override val summary: String get() = "move group $groupId ${side(after)} $beside"

        override fun applyTo(queue: QueueSnapshot, queueName: String): QueueSnapshot =
            queue.movingBeside(MediaItemId(beside), after) { it.group?.id == groupId }
    }

    @Serializable
    @SerialName("move-to-edge")
    public data class MoveToEdge(val ids: List<String>, val top: Boolean) : QueueEdit {
        override val summary: String get() = "move ${ids.described()} to the ${if (top) "top" else "bottom"}"

        override fun applyTo(queue: QueueSnapshot, queueName: String): QueueSnapshot =
            queue.movingAll(ids.map(::MediaItemId), top)
    }

    @Serializable
    @SerialName("move-group-to")
    public data class MoveGroupTo(val groupId: String, val to: GroupDestination) : QueueEdit {
        override val summary: String get() = "move group $groupId to $to"

        override fun applyTo(queue: QueueSnapshot, queueName: String): QueueSnapshot = queue.movingGroup(groupId, to)
    }

    @Serializable
    @SerialName("remove")
    public data class Remove(val ids: List<String>) : QueueEdit {
        override val summary: String get() = "remove ${ids.described()}"

        override fun applyTo(queue: QueueSnapshot, queueName: String): QueueSnapshot =
            queue.removingAll(ids.mapTo(HashSet(), ::MediaItemId))
    }

    @Serializable
    @SerialName("remove-group")
    public data class RemoveGroup(val groupId: String) : QueueEdit {
        override val summary: String get() = "remove group $groupId"

        override fun applyTo(queue: QueueSnapshot, queueName: String): QueueSnapshot =
            queue.removing { it.group?.id == groupId }
    }

    @Serializable
    @SerialName("clear")
    public data object Clear : QueueEdit {
        override val summary: String get() = "clear"

        override fun applyTo(queue: QueueSnapshot, queueName: String): QueueSnapshot = QueueSnapshot()
    }

    @Serializable
    @SerialName("shuffle-up-next")
    public data class ShuffleUpNext(val seed: Long) : QueueEdit {
        override val summary: String get() = "shuffle up next (seed $seed)"

        override fun applyTo(queue: QueueSnapshot, queueName: String): QueueSnapshot =
            queue.shuffledAfterCurrent(Random(seed))
    }

    @Serializable
    @SerialName("shuffle-group")
    public data class ShuffleGroup(val groupId: String, val seed: Long) : QueueEdit {
        override val summary: String get() = "shuffle inside group $groupId (seed $seed)"

        override fun applyTo(queue: QueueSnapshot, queueName: String): QueueSnapshot =
            queue.shufflingWithin(groupId, Random(seed))
    }

    @Serializable
    @SerialName("shuffle-group-order")
    public data class ShuffleGroupOrder(val seed: Long) : QueueEdit {
        override val summary: String get() = "shuffle the order of the groups (seed $seed)"

        override fun applyTo(queue: QueueSnapshot, queueName: String): QueueSnapshot =
            queue.shufflingGroupOrder(Random(seed))
    }

    @Serializable
    @SerialName("shuffle-and-play-group")
    public data class ShuffleAndPlayGroup(val groupId: String, val seed: Long) : QueueEdit {
        override val summary: String get() = "shuffle and play group $groupId (seed $seed)"

        override val startsAnItem: Boolean get() = true

        override fun applyTo(queue: QueueSnapshot, queueName: String): QueueSnapshot =
            queue.shufflingToPlay(groupId, Random(seed))

        override fun starts(edited: QueueSnapshot): MediaItemId? =
            edited.entries.firstOrNull { it.group?.id == groupId }?.item?.item?.id
    }

    @Serializable
    @SerialName("shuffle-together")
    public data class ShuffleTogether(
        val ids: List<String>,
        val groupId: String,
        val title: String,
        val seed: Long,
    ) : QueueEdit {
        override val summary: String get() = "shuffle ${ids.described()} together as \"$title\" (seed $seed)"

        override fun applyTo(queue: QueueSnapshot, queueName: String): QueueSnapshot =
            queue.shufflingTogether(ids.mapTo(HashSet(), ::MediaItemId), QueueGroup(groupId, title), Random(seed))
    }

    @Serializable
    @SerialName("set-order")
    public data class SetOrder(val ids: List<String>) : QueueEdit {
        override val summary: String get() = "set the order of ${ids.size}"

        override val needsTheSamePlaying: Boolean get() = true

        override fun applyTo(queue: QueueSnapshot, queueName: String): QueueSnapshot =
            queue.orderedBy(ids.map(::MediaItemId))
    }

    @Serializable
    @SerialName("in-order")
    public data class InOrder(val ids: List<String>) : QueueEdit {
        override val summary: String get() = "put ${ids.described()} in order"

        override fun applyTo(queue: QueueSnapshot, queueName: String): QueueSnapshot =
            queue.placingInOrder(ids.map(::MediaItemId), queueName).snapshot
    }

    @Serializable
    @SerialName("current-after")
    public data class CurrentAfter(val anchor: String) : QueueEdit {
        override val summary: String get() = "put the playing item after $anchor"

        override val needsTheSamePlaying: Boolean get() = true

        override fun applyTo(queue: QueueSnapshot, queueName: String): QueueSnapshot =
            queue.placingCurrentAfter(MediaItemId(anchor), queueName).snapshot
    }

    @Serializable
    @SerialName("play-instead")
    public data class PlayInstead(val id: String) : QueueEdit {
        override val summary: String get() = "play $id instead"

        override val needsTheSamePlaying: Boolean get() = true

        override val startsAnItem: Boolean get() = true

        override fun applyTo(queue: QueueSnapshot, queueName: String): QueueSnapshot {
            val playing = queue.current?.item?.item?.id?.takeIf { it.value != id } ?: return queue
            return queue.movingBefore(MediaItemId(id), playing)
        }

        override fun starts(edited: QueueSnapshot): MediaItemId? =
            MediaItemId(id).takeIf { wanted -> edited.entries.any { it.item.item.id == wanted } }
    }

    @Serializable
    @SerialName("put-back")
    public data class PutBack(
        val item: BackupItem,
        val at: Int,
        val groupId: String? = null,
        val groupTitle: String? = null,
        val addedAtMs: Long? = null,
    ) : QueueEdit {
        override val summary: String get() = "put ${item.itemId} back at $at"

        override fun applyTo(queue: QueueSnapshot, queueName: String): QueueSnapshot {
            val playable = item.toPlayable() ?: return queue
            val group = groupId?.let { QueueGroup(it, groupTitle ?: it) }
            return queue.puttingBack(QueueEntry(playable, group, addedAtMs?.let(Instant::ofEpochMilli)), at)
        }
    }

    public companion object {
        public const val VERSION: Int = 1
    }
}

public fun QueueSnapshot.applying(edit: QueueEdit, queueName: String): QueueSnapshot = edit.applyTo(this, queueName)

/** Why [edit] is not made on [queue], when the one who asked saw [playingId] playing. Null when it is. */
public fun QueueEdit.refusal(playingId: String?, queue: QueueSnapshot): String? {
    val playingNow = queue.current?.item?.item?.id?.value
    return if (needsTheSamePlaying && playingId != null && playingId != playingNow) {
        "the phone saw $playingId playing but ${playingNow ?: "nothing"} is"
    } else {
        null
    }
}

public fun QueueEdit.rowRemovedFrom(before: QueueSnapshot): IndexedValue<QueueEntry>? {
    val only = (this as? QueueEdit.Remove)?.ids?.singleOrNull() ?: return null
    return before.entries.withIndex().firstOrNull { it.value.item.item.id.value == only }
}

public fun QueueSnapshot.editFor(drag: QueueDrag): QueueEdit? = when (drag) {
    is QueueDrag.Item -> QueueEdit.Move(idAt(drag.from), idAt(drag.to), after = drag.to > drag.from)
    is QueueDrag.Group -> placeOf(drag.groupId, movingGroupPast(drag.groupId, drag.target))
    is QueueDrag.Ignored -> null
}

private fun placeOf(groupId: String, moved: QueueSnapshot): QueueEdit? {
    val first = moved.entries.indexOfFirst { it.group?.id == groupId }
    val behind = moved.entries.drop(first).firstOrNull { it.group?.id != groupId }
    return when {
        first > 0 -> QueueEdit.MoveGroup(groupId, moved.idAt(first - 1), after = true)
        first == 0 && behind != null -> QueueEdit.MoveGroup(groupId, behind.item.item.id.value, after = false)
        else -> null
    }
}

private fun QueueSnapshot.idAt(index: Int): String = entries[index].item.item.id.value

private fun side(after: Boolean): String = if (after) "after" else "before"

private fun List<String>.described(): String =
    "x$size [${take(DESCRIBED_IDS).joinToString()}${if (size > DESCRIBED_IDS) ", …" else ""}]"

private const val DESCRIBED_IDS = 5
