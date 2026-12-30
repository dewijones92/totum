package com.dewijones92.totum.data.radio

import com.dewijones92.totum.data.discover.artistNameKey
import com.dewijones92.totum.domain.SEVERAL_ARTISTS
import com.dewijones92.totum.innertube.music.MusicSong

public fun interleaveRadios(
    batches: List<List<MusicSong>>,
    turns: List<Int> = batches.map { 1 },
    enough: Int = Int.MAX_VALUE,
): List<MusicSong> {
    val seen = mutableSetOf<String>()
    val out = mutableListOf<MusicSong>()
    val rounds = batches.zip(turns) { batch, turn -> batch.chunked(turn) }
    val longest = rounds.maxOfOrNull { it.size } ?: 0
    val leading = turns.indices.maxByOrNull { turns[it] }?.let { rounds[it].size } ?: 0
    for (round in 0 until longest) {
        if (round >= leading && out.size >= enough) break
        rounds.forEach { batch -> batch.getOrNull(round)?.filterTo(out) { seen.add(it.videoId) } }
    }
    return out
}

public const val MAX_SONGS_PER_ARTIST: Int = 3

public data class ArtistCapped(public val kept: List<MusicSong>, public val cut: List<Pair<String, Int>>)

public fun artistKey(name: String?): String? = name?.artistNameKey()?.takeIf { it.isNotEmpty() }

/** The first of several artists, as it is written. */
public fun leadArtist(name: String): String = name.split(SEVERAL_ARTISTS).first().trim()

public fun leadArtistKey(name: String?): String? = artistKey(name?.let(::leadArtist))

public fun seedArtists(batch: List<MusicSong>, seedVideoId: String?): Set<String> {
    val seed = batch.firstOrNull { it.videoId == seedVideoId } ?: batch.firstOrNull()
    return setOfNotNull(artistKey(seed?.artist))
}

public fun capPerArtist(
    songs: List<MusicSong>,
    exempt: Set<String>,
    limit: Int = MAX_SONGS_PER_ARTIST,
    exemptLimit: Int = Int.MAX_VALUE,
    always: Set<String> = emptySet(),
    key: (String?) -> String? = ::artistKey,
): ArtistCapped {
    val taken = mutableMapOf<String, Int>()
    val cut = linkedMapOf<String, Pair<String, Int>>()
    val kept = songs.filter { song ->
        val artist = key(song.artist) ?: return@filter true
        val soFar = taken.getOrDefault(artist, 0)
        if (song.videoId in always || soFar < if (artist in exempt) exemptLimit else limit) {
            taken[artist] = soFar + 1
            true
        } else {
            val name = cut[artist]?.first ?: song.artist.orEmpty().trim()
            cut[artist] = name to ((cut[artist]?.second ?: 0) + 1)
            false
        }
    }
    return ArtistCapped(kept, cut.values.toList())
}

public fun spreadArtists(
    songs: List<MusicSong>,
    after: String?,
    key: (String?) -> String? = ::leadArtistKey,
): List<MusicSong> {
    val left = songs.toMutableList()
    val counts = songs.mapNotNull { key(it.artist) }.groupingBy { it }.eachCount().toMutableMap()
    val out = ArrayList<MusicSong>(songs.size)
    var last = after
    while (left.isNotEmpty()) {
        val crowded = counts.entries.firstOrNull { it.value * 2 > left.size && it.key != last }?.key
        val at = left.indexOfFirst { song ->
            val artist = key(song.artist)
            if (crowded != null) artist == crowded else artist == null || artist != last
        }
        val next = left.removeAt(at.coerceAtLeast(0))
        last = key(next.artist)
        last?.let { counts[it] = counts.getValue(it) - 1 }
        out += next
    }
    return out
}

public fun mixTitle(titles: List<String>): String = when (titles.size) {
    0 -> "Mix"
    1 -> titles[0]
    2 -> "${titles[0]} & ${titles[1]}"
    else -> "${titles[0]}, ${titles[1]} + ${titles.size - 2} more"
}
