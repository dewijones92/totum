package com.dewijones92.totum.data.backup

import com.dewijones92.totum.data.queue.QueueEntry
import com.dewijones92.totum.data.queue.QueueGroup
import com.dewijones92.totum.domain.canonicalItemId

public fun List<QueueEntry>.groupsForBackup(): List<BackupQueueGroup> =
    filter { it.group != null }.groupBy { it.group?.id }.values.mapNotNull { rows ->
        rows.first().group?.let { BackupQueueGroup(it.id, it.title, rows.map { row -> row.item.item.id.value }) }
    }

public fun Backup.queueEntries(): List<QueueEntry> {
    val groupOf = queueGroups.flatMap { group ->
        group.itemIds.map { canonicalItemId(it) to QueueGroup(group.id, group.title) }
    }.toMap()
    return queue.mapNotNull { it.toPlayable() }.map { QueueEntry(it, groupOf[canonicalItemId(it.item.id.value)]) }
}
