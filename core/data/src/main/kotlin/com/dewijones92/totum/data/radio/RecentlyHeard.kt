package com.dewijones92.totum.data.radio

import com.dewijones92.totum.domain.canonicalItemId
import com.dewijones92.totum.innertube.music.MusicSong
import com.dewijones92.totum.stats.ListenKind
import com.dewijones92.totum.stats.StatEvent
import com.dewijones92.totum.stats.counts

public data class SongPlay(public val atMs: Long, public val skipped: Boolean)

public class RecentlyHeard(
    private val lastPlays: Map<String, SongPlay>,
    lastPlaysBySong: () -> Map<String, SongPlay> = { emptyMap() },
) {
    private val lastPlaysBySong by lazy(lastPlaysBySong)

    public val size: Int get() = lastPlays.size

    public fun lastPlay(songId: String): SongPlay? = lastPlays[songId]

    /** The latest play of any version of [song]: hearing the track rests its video too. */
    public fun lastPlay(song: MusicSong): SongPlay? =
        listOfNotNull(lastPlays[song.videoId], song.songKey?.let(lastPlaysBySong::get)).maxByOrNull { it.atMs }

    public fun rests(song: MusicSong, rest: RadioRest, nowMs: Long): Boolean {
        val play = lastPlay(song) ?: return false
        val days = if (play.skipped) rest.skippedDays else rest.heardDays
        return nowMs - play.atMs < days * DAY_MS
    }

    public companion object {
        public val NOTHING: RecentlyHeard = RecentlyHeard(emptyMap())

        public fun from(events: List<StatEvent>): RecentlyHeard {
            val latest = events.filterIsInstance<StatEvent.Listen>()
                .groupBy { canonicalItemId(it.itemId) }
                .mapValues { (_, listens) -> listens.maxBy { it.at } }
            return RecentlyHeard(latest.mapValues { (_, listen) -> listen.asPlay() }) {
                latest.values.filter { it.kind != ListenKind.PODCAST }
                    .mapNotNull { listen -> songKey(listen.title, listen.author)?.let { it to listen } }
                    .groupBy({ it.first }, { it.second })
                    .mapValues { (_, listens) -> listens.maxBy { it.at }.asPlay() }
            }
        }

        private fun StatEvent.Listen.asPlay() = SongPlay(at, skipped = !counts)

        private const val DAY_MS = 24L * 60 * 60 * 1000
    }
}
