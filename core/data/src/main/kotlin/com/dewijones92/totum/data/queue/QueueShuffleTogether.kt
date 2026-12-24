package com.dewijones92.totum.data.queue

import com.dewijones92.totum.domain.MediaItemId
import kotlin.random.Random

public fun QueueSnapshot.shufflingTogether(ids: Set<MediaItemId>, group: QueueGroup, random: Random): QueueSnapshot {
    val members = toMixIn(ids)
    if (members.size < 2) return this
    val at = entries.indexOf(members.first())
    val others = entries.filterNot { it in members }
    val mixed = members.shuffled(random).map { it.copy(group = group) }
    return rebuiltFrom(others.take(at) + mixed + others.drop(at))
}

public fun QueueSnapshot.toMixIn(ids: Set<MediaItemId>): List<QueueEntry> {
    val after = (place + 1).coerceAtLeast(0)
    return entries.drop(after).filter { it.item.item.id in ids }
}

public fun List<QueueEntry>.togetherTitle(fallback: String): String {
    val titles = mapNotNull { it.group?.title?.removePrefix("🔀 ") }.distinct()
    return if (titles.isEmpty()) fallback else "🔀 " + titles.joinToString(" + ")
}
