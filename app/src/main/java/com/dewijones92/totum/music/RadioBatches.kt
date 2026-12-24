package com.dewijones92.totum.music

import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.common.FirstUses
import com.dewijones92.totum.data.notforme.NotForMe
import com.dewijones92.totum.data.radio.RadioPickAsk
import com.dewijones92.totum.data.radio.RadioPicked
import com.dewijones92.totum.data.radio.RadioPicker
import com.dewijones92.totum.data.radio.RadioSource
import com.dewijones92.totum.data.radio.RadioSources
import com.dewijones92.totum.data.radio.RadioTurn
import com.dewijones92.totum.data.radio.RadioVariety
import com.dewijones92.totum.data.radio.RecentlyHeard
import com.dewijones92.totum.data.radio.blended
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.innertube.music.MusicResult
import com.dewijones92.totum.innertube.music.MusicSong
import com.dewijones92.totum.innertube.music.RadioBatch
import com.dewijones92.totum.innertube.music.RadioSeed
import com.dewijones92.totum.innertube.music.YouTubeMusicCatalogue
import kotlin.random.Random

internal class RadioBatches(
    private val catalogue: YouTubeMusicCatalogue,
    private val notForMe: NotForMe,
    private val variety: () -> RadioVariety,
    private val heard: suspend () -> RecentlyHeard,
    private val random: Random,
    clock: () -> Long,
) {
    private val picker = RadioPicker(random, clock)

    val dial: RadioVariety get() = variety()

    class Opening(val songs: List<MusicSong>, val main: RadioBatch, val sources: RadioSources, val made: String)

    class Answer(val batch: RadioBatch, val sources: RadioSources, val made: String)

    class Songs(val candidates: List<MusicSong>, val made: String, val mood: String?)

    fun startingAt(seed: RadioSeed): RadioSources =
        RadioSources.from(seed, turn = if (random.nextBoolean()) 0 else SECOND_HALF)

    suspend fun open(from: RadioSources, why: String, queued: List<String>): MusicResult<Opening> {
        val main = when (val answer = ask(from, from.main(), queued)) {
            is MusicResult.Failure -> return answer
            is MusicResult.Success -> answer.value
        }
        val second = main.sources.second(dial)
        val farther = second?.let { turn ->
            when (val answer = ask(main.sources, turn, emptyList())) {
                is MusicResult.Success -> answer.value
                is MusicResult.Failure -> null.also {
                    Diag.warn(
                        "radio",
                        "dewidebug radio $why: the second source (${turn.kind.diagName}) failed (${answer.detail}), " +
                            "so going on with ${main.made}",
                    )
                }
            }
        }
        if (second == null) Diag.log("radio", "dewidebug radio $why: one source, because ${whyOne(main.sources)}")
        return MusicResult.Success(
            Opening(
                songs = dial.blended(main.batch.songs, farther?.batch?.songs.orEmpty()),
                main = main.batch,
                sources = farther?.sources ?: main.sources,
                made = listOfNotNull(main.made, farther?.made).joinToString(" + "),
            ),
        )
    }

    suspend fun ask(sources: RadioSources, turn: RadioTurn, queued: List<String>): MusicResult<Answer> {
        val (source, name) = sourceFor(turn, queued)
            ?: return MusicResult.Failure("no song of the station is queued to carry on from")
        return when (val result = catalogue.radio(source.seed, source.token)) {
            is MusicResult.Failure -> result
            is MusicResult.Success -> MusicResult.Success(
                Answer(result.value, sources.answered(turn, source, result.value), "$name ${result.value.songs.size}"),
            )
        }
    }

    private fun sourceFor(turn: RadioTurn, queued: List<String>): Pair<RadioSource, String>? = when (turn) {
        is RadioTurn.Ask -> turn.source to turn.kind.diagName
        is RadioTurn.CarryOn -> queued.lastOrNull()?.let { songSource(it) to "carrying on from its last song $it" }
        is RadioTurn.FurtherOut -> queued.drop(queued.size / 2).randomOrNull(random)
            ?.let { songSource(it) to "a song further out $it" }
    }

    private fun songSource(id: String) = RadioSource(RadioSeed.forSong(id))

    suspend fun pick(why: String, from: Songs, ask: RadioPickAsk): List<MusicSong> {
        val wanted = notForMe.without(from.candidates, "radio $why") { MediaItemId(it.videoId) }
        val asked = ask.copy(heard = if (ask.variety.rest == null) RecentlyHeard.NOTHING else heard())
        val picked = picker.pick(wanted, asked)
        log(why, from, asked, picked, notForMe = from.candidates.size - wanted.size)
        return picked.kept
    }

    private fun log(why: String, from: Songs, ask: RadioPickAsk, picked: RadioPicked, notForMe: Int) {
        val dial = ask.variety
        val cut = picked.cut.sumOf { it.second }
        val names = picked.cut.sortedByDescending { it.second }.take(ARTISTS_NAMED)
            .joinToString { (artist, count) -> "$count from $artist" }.ifEmpty { "no artist over the cap" }
        val seedCap = if (ask.ownSongsStation || dial.rest == null) "exempt" else dial.perSeedArtist.toString()
        Diag.log(
            "radio",
            "dewidebug radio $why: dial=${dial.diagName} T=${dial.temperature} sources=[${from.made}] " +
                "mood=${from.mood ?: "any"} candidates=${from.candidates.size} " +
                "notForMe=$notForMe " +
                "rested=${picked.rested} (${picked.restedAfterSkip} skipped early) putBack=${picked.putBack} " +
                "doubles=${picked.doubles} " +
                "uploads=${picked.uploadsLeftOut} left out, ${picked.uploadsPutBack} put back " +
                "labels=[${labelsOf(from.candidates)}] " +
                "capped=$cut ($names) opener=${openerOf(picked)} -> ${picked.kept.size} song(s) " +
                "[cap=${dial.perArtist} seedArtistCap=$seedCap " +
                "seedArtists=${ask.seedArtists.ifEmpty { setOf("none") }} restDays=${dial.rest?.heardDays ?: "none"} " +
                "restDaysAfterSkip=${dial.rest?.skippedDays ?: "none"} songsInListeningLog=${ask.heard.size}]",
        )
        if (dial.rest != null && picked.kept.isNotEmpty()) {
            FirstUses.note(
                FirstUses.Feature.RADIO_VARIETY,
                "dial=${dial.diagName} sources=${from.made} candidates=${from.candidates.size}",
                "${picked.kept.size} kept, ${picked.rested} rested, $cut capped",
            )
        }
    }

    private fun labelsOf(songs: List<MusicSong>): String =
        songs.groupingBy { it.origin.diagName }.eachCount().entries.joinToString { (label, count) -> "$label $count" }

    private fun openerOf(picked: RadioPicked): String =
        "${picked.kept.firstOrNull()?.videoId ?: "nothing"} (${picked.opener.diagName})"

    private fun whyOne(sources: RadioSources): String = when {
        sources.mood != null -> "the mood \"${sources.mood?.name}\" is the station's source"
        dial == RadioVariety.FAMILIAR -> "the dial is ${dial.diagName}"
        !sources.hasFartherSource -> "YouTube offered no Discover or Deep cuts for it"
        else -> "its Discover and Deep cuts have run out"
    }

    private companion object {
        const val SECOND_HALF = 2
        const val ARTISTS_NAMED = 5
    }
}
