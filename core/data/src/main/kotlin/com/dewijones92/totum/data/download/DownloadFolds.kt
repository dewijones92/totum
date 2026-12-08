package com.dewijones92.totum.data.download

import com.dewijones92.totum.data.torrent.TorrentNames
import com.dewijones92.totum.domain.KindEmoji
import com.dewijones92.totum.domain.MediaContentKind
import com.dewijones92.totum.domain.TorrentIds

public sealed interface Folded<out T> {
    public data class One<T>(val entry: T) : Folded<T>

    public data class Many<T>(
        val hash: String,
        val title: String,
        val entries: List<T>,
        val emoji: String = KindEmoji.GROUP_FALLBACK,
    ) : Folded<T>
}

public object DownloadFolds {

    public fun <T> fold(
        entries: List<T>,
        idOf: (T) -> String,
        titleOf: (T) -> String?,
        kindOf: (T) -> MediaContentKind? = { null },
    ): List<Folded<T>> {
        val byHash = entries.groupBy { TorrentIds.hashOf(idOf(it)) }
        val emitted = mutableSetOf<String>()
        return entries.mapNotNull { entry ->
            val hash = TorrentIds.hashOf(idOf(entry))
            val members = hash?.let { byHash[it] }
            when {
                hash == null || members == null || members.size < 2 -> Folded.One(entry)
                emitted.add(hash) -> Folded.Many(
                    hash,
                    titleOf(members, hash, titleOf),
                    members,
                    KindEmoji.ofGroup(members.map(kindOf)),
                )
                else -> null
            }
        }
    }

    public fun finishedCounts(finishedIds: Collection<String>): Map<String, Int> =
        finishedIds.distinct()
            .mapNotNull { TorrentIds.hashOf(it) }
            .groupingBy { it }
            .eachCount()

    public fun progress(finished: Int, total: Int, inFlight: List<Float?>): Float? {
        if (total <= 0) return null
        val whole = finished + inFlight.sumOf { (it ?: 0f).coerceIn(0f, 1f).toDouble() }
        return (whole / total).toFloat().coerceIn(0f, 1f)
    }

    private fun <T> titleOf(members: List<T>, hash: String, titleOf: (T) -> String?): String {
        val named = members.firstNotNullOfOrNull { titleOf(it)?.takeIf(String::isNotBlank) }
        return named?.let(TorrentNames::clean) ?: hash.take(HASH_CHARS)
    }

    private const val HASH_CHARS = 12
}
