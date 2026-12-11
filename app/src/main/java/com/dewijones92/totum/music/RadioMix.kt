package com.dewijones92.totum.music

import com.dewijones92.totum.innertube.music.MusicSong

fun interleaveRadios(batches: List<List<MusicSong>>): List<MusicSong> {
    val seen = mutableSetOf<String>()
    val out = mutableListOf<MusicSong>()
    val longest = batches.maxOfOrNull { it.size } ?: 0
    for (i in 0 until longest) {
        batches.forEach { batch -> batch.getOrNull(i)?.takeIf { seen.add(it.videoId) }?.let(out::add) }
    }
    return out
}

const val MAX_SONGS_PER_ARTIST: Int = 3

data class ArtistCapped(val kept: List<MusicSong>, val cut: List<Pair<String, Int>>)

fun artistKey(name: String?): String? = name?.trim()?.lowercase()?.takeIf { it.isNotEmpty() }

fun seedArtists(batch: List<MusicSong>, seedVideoId: String?): Set<String> {
    val seed = batch.firstOrNull { it.videoId == seedVideoId } ?: batch.firstOrNull()
    return setOfNotNull(artistKey(seed?.artist))
}

fun capPerArtist(
    songs: List<MusicSong>,
    exempt: Set<String>,
    limit: Int = MAX_SONGS_PER_ARTIST,
): ArtistCapped {
    val taken = mutableMapOf<String, Int>()
    val cut = linkedMapOf<String, Pair<String, Int>>()
    val kept = songs.filter { song ->
        val key = artistKey(song.artist)
        if (key == null || key in exempt) return@filter true
        val soFar = taken.getOrDefault(key, 0)
        if (soFar < limit) {
            taken[key] = soFar + 1
            true
        } else {
            val name = cut[key]?.first ?: song.artist.orEmpty().trim()
            cut[key] = name to ((cut[key]?.second ?: 0) + 1)
            false
        }
    }
    return ArtistCapped(kept, cut.values.toList())
}

fun mixTitle(titles: List<String>): String = when (titles.size) {
    0 -> "Mix"
    1 -> titles[0]
    2 -> "${titles[0]} & ${titles[1]}"
    else -> "${titles[0]}, ${titles[1]} + ${titles.size - 2} more"
}
