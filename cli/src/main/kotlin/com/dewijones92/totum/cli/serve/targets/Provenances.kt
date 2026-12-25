package com.dewijones92.totum.cli.serve.targets

import com.dewijones92.totum.data.targets.Requester
import com.dewijones92.totum.data.targets.TargetEntry
import com.dewijones92.totum.data.targets.TargetReporting
import com.dewijones92.totum.domain.PlayableItem
import java.util.concurrent.ConcurrentHashMap

internal class Provenances {
    private class Who(val addedBy: String?, val reports: Boolean, val loop: Boolean, val phoneId: String?)

    private val byItem = ConcurrentHashMap<String, Who>()

    fun note(items: List<PlayableItem>, from: Requester?, ownerId: String?, loop: Boolean) {
        val who = Who(from?.label, TargetReporting.reports(from, ownerId), loop, from?.id)
        items.forEach { byItem[it.item.id.value] = who }
    }

    fun restore(entries: List<TargetEntry>, phones: Map<String, String>) {
        entries.forEach {
            byItem[it.item.itemId] = Who(it.addedBy, it.reportsToYouTube, it.loop, phones[it.item.itemId])
        }
    }

    fun loops(itemId: String): Boolean = byItem[itemId]?.loop == true

    fun phoneOf(itemId: String): String? = byItem[itemId]?.phoneId

    fun phonesOf(itemIds: List<String>): Map<String, String> =
        itemIds.mapNotNull { id -> phoneOf(id)?.let { id to it } }.toMap()

    fun stamp(entry: TargetEntry): TargetEntry {
        val who = byItem[entry.item.itemId]
        return entry.copy(addedBy = who?.addedBy, reportsToYouTube = who?.reports == true, loop = who?.loop == true)
    }
}
