package com.dewijones92.totum.karaoke

import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.common.HttpUrl
import com.dewijones92.totum.data.net.FetchResult
import com.dewijones92.totum.data.net.HttpTextFetcher
import com.dewijones92.totum.data.targets.KaraokePageAsk
import com.dewijones92.totum.domain.KaraokeIds
import com.dewijones92.totum.domain.KaraokeSongId
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.PlayRoute
import com.dewijones92.totum.domain.PlayableItem
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.concurrent.ConcurrentHashMap
import kotlin.time.Duration

/** The owner's karaoke page, as the phone uses it (ADR 305). */
class Karaoke(
    private val choices: KaraokeChoices,
    fetcher: HttpTextFetcher,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    private val reader = KaraokeReader { address -> fetcher.fetch(address).asAnswer() }
    private val reading = Mutex()

    @Volatile
    private var last: LastRead? = null
    private val seen = ConcurrentHashMap<KaraokeSongId, KaraokeSong>()

    val settings: StateFlow<KaraokeSettings> = choices.settings

    private val _withBothVersions = MutableStateFlow<Set<KaraokeSongId>>(emptySet())

    /** The songs looked up so far that the page has both with and without the singer. */
    val withBothVersions: StateFlow<Set<KaraokeSongId>> = _withBothVersions.asStateFlow()

    /** The choice that the file which was last given out for a song was picked by. */
    private val pickedFor = MutableStateFlow<Map<KaraokeSongId, Singer>>(emptyMap())

    /** The choice for which the page was last asked for a file, whatever it said; empty after a new choice. */
    private val askedFor = MutableStateFlow<Map<KaraokeSongId, Singer>>(emptyMap())

    private val startsAt = MutableStateFlow<Map<KaraokeSongId, Duration>>(emptyMap())

    /**
     * Where [song] starts in the file that was last given out for it. Only the file says so: a film on a TV, or one
     * whose picture was given up, shows no picture here and still has what comes before the song.
     */
    fun startsAtMs(song: KaraokeSongId): Flow<Long> =
        startsAt.map { it[song]?.inWholeMilliseconds ?: 0 }.distinctUntilChanged()

    private val _withParts = MutableStateFlow<Map<KaraokeSongId, KaraokeTracks>>(emptyMap())

    /** The songs looked up so far whose parts the page has one by one. */
    val withParts: StateFlow<Map<KaraokeSongId, KaraokeTracks>> = _withParts.asStateFlow()

    fun setAddress(address: String) {
        choices.setAddress(address)
        last = null
        _withBothVersions.value = emptySet()
        _withParts.value = emptyMap()
    }

    fun setSinger(singer: Singer) = choosing { choices.setSinger(singer) }

    fun setVolumes(volumes: TrackVolumes?, singerBackAt: Float? = null) =
        choosing { choices.setVolumes(volumes, singerBackAt) }

    private fun choosing(choose: () -> Unit) {
        val before = settings.value.singer
        choose()
        if (settings.value.singer != before) askedFor.value = emptyMap()
    }

    /** Whether the page has another file of [song] for what is chosen now than the one that was last given out. */
    fun hasAnotherFileNow(song: KaraokeSongId): Boolean =
        song in withBothVersions.value && pickedFor.value[song] != settings.value.singer

    /** Whether the page was asked for that file already since the choice was made, and did not give it. */
    fun wasAskedForIt(song: KaraokeSongId): Boolean = askedFor.value[song] == settings.value.singer

    /**
     * Always asks the page. When the address was changed meanwhile, the answer is dropped
     * and the new page is asked.
     */
    suspend fun songs(): KaraokeAnswer<List<KaraokeSong>> {
        while (true) {
            val asked = settings.value.address
            val answer = KaraokePage({ asked }, reader).songs()
            if (asked == settings.value.address) {
                Diag.log("karaoke", "dewidebug the list of songs: ${answer.inWords { "${it.size} song(s)" }}")
                keep(asked, answer.orNull())
                return answer
            }
            Diag.log("karaoke", "dewidebug the address was changed while the list was read, so that list is not kept")
        }
    }

    /**
     * The picture of [song] today. A list that is a few minutes old will do, so that a page of rows asks once, and
     * for a short while so does the news that the page does not answer: else each row would wait for it in turn.
     */
    suspend fun pictureOf(song: KaraokeSongId): HttpUrl? = reading.withLock {
        val good = last?.takeIf { it.isGood(settings.value.address, clock()) }
        val songs = if (good != null) good.songs else songs().orNull()
        songs?.firstOrNull { it.id == song }?.picture
    }

    /** Where [route]'s song plays from right now, or null when the page cannot say. */
    suspend fun lookUp(route: PlayRoute.KaraokeStream): PlayRoute.AudioStream? {
        val kind = if (route.soundOnly) KaraokeFileKind.SOUND else KaraokeFileKind.FILM
        val chosen = settings.value
        val asked = chosen.address
        val singer = chosen.singer
        askedFor.update { it + (route.song to singer) }
        val answer = KaraokePage({ asked }, reader).lookUp(route.song, kind, singer)
        Diag.log(
            "karaoke",
            "dewidebug ${route.playable.item.id.value} $kind singer=$singer -> " +
                answer.inWords {
                    val file = it.choice.file
                    "singer=${file.singer} canSwitch=${it.choice.canSwitch} startsAt=${file.songStartsAt} " +
                        "parts=${it.tracks?.parts}"
                },
        )
        val found = answer.orNull()?.takeIf { asked == settings.value.address } ?: return null
        remember(listOf(found.song))
        _withBothVersions.update { if (found.choice.canSwitch) it + route.song else it - route.song }
        pickedFor.update { it + (route.song to singer) }
        startsAt.update { it + (route.song to found.choice.file.songStartsAt) }
        _withParts.update { songs -> found.tracks?.let { songs + (route.song to it) } ?: (songs - route.song) }
        val item = route.playable.item.copy(mediaUrl = found.choice.file.address, thumbnailUrl = found.song.picture)
        return PlayRoute.AudioStream(route.playable.copy(item = item), viaAudioOnlyUrl = route.soundOnly)
    }

    /** The words of [song], timed from where the song starts. [startsAtMs] says where that is in what plays. */
    suspend fun words(song: KaraokeSongId): KaraokeAnswer<List<SungLine>> {
        val asked = settings.value.address
        val answer = KaraokePage({ asked }, reader).words(song)
        val told = answer.inWords { "${it.size} line(s)" }
        Diag.log("karaoke", "dewidebug ${KaraokeIds.id(song).value} words -> $told")
        return answer.takeIf { asked == settings.value.address } ?: KaraokeAnswer.No(KaraokeProblem.SONG_IS_GONE)
    }

    /** A song read since the app started, with its name. */
    fun known(id: MediaItemId): PlayableItem? = KaraokeIds.parse(id)?.let(seen::get)?.toPlayable()

    private fun keep(address: String, songs: List<KaraokeSong>?) {
        if (songs == null && last?.takeIf { it.isGood(settings.value.address, clock()) }?.songs != null) return
        last = LastRead(address, clock(), songs)
        remember(songs.orEmpty())
    }

    private fun remember(songs: List<KaraokeSong>) {
        songs.forEach { seen[it.id] = it }
        choices.remember(
            ids = songs.flatMapTo(mutableSetOf()) { listOf(KaraokeIds.id(it.id).value, "/${it.id.value}") },
            names = songs.flatMapTo(mutableSetOf()) { listOf(it.title.both, it.credit.both) },
        )
    }

    /** [songs] is null when the page gave none. */
    private class LastRead(private val address: String, private val atMs: Long, val songs: List<KaraokeSong>?) {
        fun isGood(addressNow: String, now: Long): Boolean =
            address == addressNow && now - atMs < if (songs == null) NO_ANSWER_GOOD_FOR_MS else LIST_GOOD_FOR_MS
    }

    private companion object {
        const val LIST_GOOD_FOR_MS = 5 * 60_000L
        const val NO_ANSWER_GOOD_FOR_MS = 30_000L
    }
}

/** What the Pi needs to find the songs, or null while there is no page. */
fun Karaoke.page(): KaraokePageAsk? =
    settings.value.takeIf { it.isOn }?.let { KaraokePageAsk(it.address, it.singer == Singer.ON) }

private fun FetchResult.asAnswer(): KaraokeAnswer<String> = when (this) {
    is FetchResult.Success -> KaraokeAnswer.Ok(body)
    is FetchResult.Failure -> KaraokeAnswer.No(KaraokeProblem.ofNoFile(httpStatus))
}

private fun <T> KaraokeAnswer<T>.inWords(ok: (T) -> String): String = when (this) {
    is KaraokeAnswer.Ok -> ok(value)
    is KaraokeAnswer.No -> "no: $why"
}
