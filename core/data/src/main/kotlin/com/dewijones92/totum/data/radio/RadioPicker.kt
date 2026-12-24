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
)

public data class RadioPicked(
    public val kept: List<MusicSong>,
    public val cut: List<Pair<String, Int>>,
    public val rested: Int = 0,
    public val restedAfterSkip: Int = 0,
    public val putBack: Int = 0,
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
        val (resting, fresh) = candidates.filterNot { it.videoId in openingIds }
            .partition { ask.heard.rests(it.videoId, rest, now) }

        val capped = cap(opening + sampled(fresh, ask.variety.temperature), openingIds, ask)
        val room = (ENOUGH_SONGS - capped.kept.size).coerceAtLeast(0)
        val waiting = resting.sortedWith(
            compareBy<MusicSong>({ ask.heard.lastPlay(it.videoId)?.skipped }, { ask.heard.lastPlay(it.videoId)?.atMs }),
        )
        val keptIds = capped.kept.mapTo(HashSet()) { it.videoId }
        val putBack = if (room == 0) {
            emptyList()
        } else {
            cap(capped.kept + waiting, keptIds, ask).kept.filterNot { it.videoId in keptIds }.take(room)
        }

        val rested = resting - putBack.toSet()
        val following = capped.kept.drop(opening.size) + putBack
        val before = opening.lastOrNull()?.let { leadArtistKey(it.artist) } ?: leadArtistKey(ask.afterArtist)
        return RadioPicked(
            kept = opening + spreadArtists(following, before),
            cut = capped.cut,
            rested = rested.size,
            restedAfterSkip = rested.count { ask.heard.lastPlay(it.videoId)?.skipped == true },
            putBack = putBack.size,
        )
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
