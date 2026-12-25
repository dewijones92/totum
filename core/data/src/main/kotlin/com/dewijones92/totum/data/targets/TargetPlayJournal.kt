package com.dewijones92.totum.data.targets

import com.dewijones92.totum.data.backup.BackupItem
import com.dewijones92.totum.data.backup.toBackup
import kotlinx.serialization.EncodeDefault
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.Serializable

@Serializable
public data class TargetPlayEntry(
    val seq: Long,
    val targetId: String,
    val label: String,
    val item: BackupItem,
    val atMs: Long,
)

@OptIn(ExperimentalSerializationApi::class)
@Serializable
public data class TargetPlaysAnswer(
    val epoch: String,
    val latest: Long,
    val plays: List<TargetPlayEntry> = emptyList(),
    @EncodeDefault(EncodeDefault.Mode.NEVER) val places: DevicePlacesAnswer? = null,
)

public class TargetPlayJournal(
    public val epoch: String,
    firstSeq: Long,
    held: List<TargetPlayEntry>,
    private val clock: () -> Long,
    private val maxPlays: Int = MAX_PLAYS,
    private val maxAgeMs: Long = MAX_AGE_MS,
) {
    private var nextSeq: Long = maxOf(firstSeq, (held.maxOfOrNull { it.seq } ?: 0L) + 1)
    private val entries = ArrayDeque(held.sortedBy { it.seq })

    public val latest: Long get() = nextSeq - 1

    public val size: Int get() = entries.size

    public fun all(): List<TargetPlayEntry> = entries.toList()

    public fun append(began: List<TargetPlayBegan>): List<TargetPlayEntry> {
        val now = clock()
        return began.map { play ->
            TargetPlayEntry(nextSeq++, play.target.id, play.target.markLabel(), play.item.toBackup(), now)
        }.also { entries.addAll(it) }
    }

    public fun prune(): List<TargetPlayEntry> {
        val cutoff = clock() - maxAgeMs
        val gone = ArrayList<TargetPlayEntry>()
        while (entries.isNotEmpty() && (entries.first().atMs < cutoff || entries.size > maxPlays)) {
            gone += entries.removeFirst()
        }
        return gone
    }

    public fun answer(after: Long?, limit: Int = ANSWER_LIMIT): TargetPlaysAnswer {
        val wanted = if (after == null) emptyList() else entries.filter { it.seq > after }.take(limit)
        return TargetPlaysAnswer(epoch, latest, wanted)
    }

    public companion object {
        public const val MAX_PLAYS: Int = 500
        public const val MAX_AGE_MS: Long = 30L * 24 * 60 * 60 * 1000
        public const val ANSWER_LIMIT: Int = 200
    }
}
