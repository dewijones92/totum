package com.dewijones92.totum.data.radio

import com.dewijones92.totum.innertube.music.MusicSong
import kotlin.math.ln
import kotlin.random.Random

public data class RadioPickAsk(
    public val variety: RadioVariety,
    public val seedArtists: Set<String> = emptySet(),
    public val heard: RecentlyHeard = RecentlyHeard.NOTHING,
    public val opensWith: List<String> = emptyList(),
    public val afterArtist: String? = null,
    public val ownSongsStation: Boolean = false,
    public val opensWithSeedArtist: Boolean = false,
    public val songsTaken: Set<String> = emptySet(),
)

public enum class RadioOpener(public val diagName: String) {
    YOUTUBES_ORDER("the first in YouTube's order"),
    CHOSEN("the song it was started from"),
    SEED_ARTIST("a fresh song by the seed's artist"),
    FIRST_LEFT("the first left, as the song or artist to open with has nothing fresh here"),
    CARRIES_ON("none, as it carries on from what is queued"),
}

public data class RadioPicked(
    public val kept: List<MusicSong>,
    public val cut: List<Pair<String, Int>>,
    public val rested: Int = 0,
    public val restedAfterSkip: Int = 0,
    public val putBack: Int = 0,
    public val opener: RadioOpener = RadioOpener.YOUTUBES_ORDER,
    public val doubles: Int = 0,
    public val uploadsLeftOut: Int = 0,
    public val uploadsPutBack: Int = 0,
)

public class RadioPicker(
    private val random: Random = Random.Default,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    public fun pick(candidates: List<MusicSong>, ask: RadioPickAsk): RadioPicked {
        val rest = ask.variety.rest
            ?: return capPerArtist(candidates, ask.seedArtists).let { RadioPicked(it.kept, it.cut) }
        val now = clock()
        val byId = candidates.associateBy { it.videoId }
        val opening = ask.opensWith.distinct().mapNotNull(byId::get)
        val openingIds = opening.mapTo(HashSet()) { it.videoId }
        val others = candidates.filterNot { it.videoId in openingIds }
        val songs = others.oneVersionEach(taken = ask.songsTaken + opening.songKeys())
        val (official, uploads) = songs.partition { it.origin.isOfficial }
        val (resting, fresh) = official.partition { ask.heard.rests(it, rest, now) }

        val capped = cap(opening + sampled(fresh, ask.variety.temperature), openingIds, ask)
        val room = (ENOUGH_SONGS - capped.kept.size).coerceAtLeast(0)
        val waiting = longestUnheardFirst(resting, ask.heard) + longestUnheardFirst(uploads, ask.heard)
        val keptIds = capped.kept.mapTo(HashSet()) { it.videoId }
        val back = if (room == 0) {
            emptyList()
        } else {
            cap(capped.kept + waiting, keptIds, ask).kept.filterNot { it.videoId in keptIds }.take(room)
        }

        val (putBack, uploadsBack) = back.partition { it.origin.isOfficial }
        val rested = resting - putBack.toSet()
        val fresher = capped.kept.drop(opening.size)
        val first = opening.ifEmpty { listOfNotNull(freshBySeedArtist(fresher, ask)) }
        val following = (fresher + back).filterNot { it in first }
        val before = first.lastOrNull()?.let { leadArtistKey(it.artist) } ?: leadArtistKey(ask.afterArtist)
        return RadioPicked(
            kept = first + spreadArtists(following, before),
            cut = capped.cut,
            rested = rested.size,
            restedAfterSkip = rested.count { ask.heard.lastPlay(it)?.skipped == true },
            putBack = putBack.size,
            opener = openerOf(opening, first, ask),
            doubles = others.size - songs.size,
            uploadsLeftOut = uploads.size - uploadsBack.size,
            uploadsPutBack = uploadsBack.size,
        )
    }

    private fun openerOf(chosen: List<MusicSong>, first: List<MusicSong>, ask: RadioPickAsk): RadioOpener = when {
        chosen.isNotEmpty() -> RadioOpener.CHOSEN
        first.isNotEmpty() -> RadioOpener.SEED_ARTIST
        ask.opensWithSeedArtist || ask.opensWith.isNotEmpty() -> RadioOpener.FIRST_LEFT
        else -> RadioOpener.CARRIES_ON
    }

    private fun longestUnheardFirst(songs: List<MusicSong>, heard: RecentlyHeard): List<MusicSong> =
        songs.map { it to heard.lastPlay(it) }
            .sortedWith(compareBy({ it.second?.skipped }, { it.second?.atMs }))
            .map { it.first }

    private fun freshBySeedArtist(fresh: List<MusicSong>, ask: RadioPickAsk): MusicSong? {
        if (!ask.opensWithSeedArtist) return null
        val artists = ask.seedArtists.mapNotNull(::leadArtistKey)
        return fresh.firstOrNull { leadArtistKey(it.artist) in artists }
    }

    private fun cap(songs: List<MusicSong>, always: Set<String>, ask: RadioPickAsk) = capPerArtist(
        songs,
        exempt = ask.seedArtists.mapNotNullTo(HashSet(), ::leadArtistKey),
        limit = ask.variety.perArtist,
        exemptLimit = if (ask.ownSongsStation) Int.MAX_VALUE else ask.variety.perSeedArtist,
        always = always,
        key = ::leadArtistKey,
    )

    private fun sampled(songs: List<MusicSong>, temperature: Double): List<MusicSong> =
        songs.mapIndexed { rank, song -> song to temperature * gumbel() - ln(1.0 + rank) }
            .sortedByDescending { it.second }
            .map { it.first }

    private fun gumbel(): Double = -ln(-ln(random.nextDouble().coerceIn(SMALLEST, 1 - SMALLEST)))

    public companion object {
        public const val ENOUGH_SONGS: Int = 10
        private const val SMALLEST = 1e-12
    }
}
