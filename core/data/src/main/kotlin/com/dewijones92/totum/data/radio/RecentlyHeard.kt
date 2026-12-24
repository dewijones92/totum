package com.dewijones92.totum.data.radio

import com.dewijones92.totum.domain.canonicalItemId
import com.dewijones92.totum.stats.StatEvent
import com.dewijones92.totum.stats.counts

public data class SongPlay(public val atMs: Long, public val skipped: Boolean)

public class RecentlyHeard(private val lastPlays: Map<String, SongPlay>) {
    public val size: Int get() = lastPlays.size

    public fun lastPlay(songId: String): SongPlay? = lastPlays[songId]

    public fun rests(songId: String, rest: RadioRest, nowMs: Long): Boolean {
        val play = lastPlays[songId] ?: return false
        val days = if (play.skipped) rest.skippedDays else rest.heardDays
        return nowMs - play.atMs < days * DAY_MS
    }

    public companion object {
        public val NOTHING: RecentlyHeard = RecentlyHeard(emptyMap())

        public fun from(events: List<StatEvent>): RecentlyHeard = RecentlyHeard(
            events.filterIsInstance<StatEvent.Listen>()
                .groupBy { canonicalItemId(it.itemId) }
                .mapValues { (_, listens) -> listens.maxBy { it.at }.let { SongPlay(it.at, skipped = !it.counts) } },
        )

        private const val DAY_MS = 24L * 60 * 60 * 1000
    }
}
