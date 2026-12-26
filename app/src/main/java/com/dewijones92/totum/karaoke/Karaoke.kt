package com.dewijones92.totum.karaoke

import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.common.HttpUrl
import com.dewijones92.totum.data.net.FetchResult
import com.dewijones92.totum.data.net.HttpTextFetcher
import com.dewijones92.totum.domain.KaraokeIds
import com.dewijones92.totum.domain.KaraokeSongId
import com.dewijones92.totum.domain.PlayRoute
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** The owner's karaoke page, as the phone uses it (ADR 305). */
class Karaoke(
    private val choices: KaraokeChoices,
    fetcher: HttpTextFetcher,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    private val page = KaraokePage({ choices.settings.value.address }) { address -> fetcher.fetch(address).asAnswer() }
    private val reading = Mutex()
    private var held: Pair<Long, List<KaraokeSong>>? = null

    val settings: StateFlow<KaraokeSettings> = choices.settings

    private val _withBothVersions = MutableStateFlow<Set<KaraokeSongId>>(emptySet())

    /** The songs looked up so far that the page has both with and without the singer. */
    val withBothVersions: StateFlow<Set<KaraokeSongId>> = _withBothVersions.asStateFlow()

    fun setAddress(address: String) {
        held = null
        choices.setAddress(address)
    }

    fun setSinger(singer: Singer) = choices.setSinger(singer)

    suspend fun songs(): KaraokeAnswer<List<KaraokeSong>> = page.songs().also { answer ->
        answer.orNull()?.let(::keep)
        Diag.log("karaoke", "dewidebug the list of songs: ${answer.inWords { "${it.size} song(s)" }}")
    }

    /** The picture of [song] today; a list that is a few minutes old will do, so that a page of rows asks once. */
    suspend fun pictureOf(song: KaraokeSongId): HttpUrl? = reading.withLock {
        val fresh = held?.takeIf { clock() - it.first < LIST_GOOD_FOR_MS }?.second ?: songs().orNull()
        fresh?.firstOrNull { it.id == song }?.picture
    }

    /** Where [route]'s song plays from right now, or null when the page cannot say. */
    suspend fun lookUp(route: PlayRoute.KaraokeStream): PlayRoute.AudioStream? {
        val kind = if (route.soundOnly) KaraokeFileKind.SOUND else KaraokeFileKind.FILM
        val singer = settings.value.singer
        val answer = page.lookUp(route.song, kind, singer)
        Diag.log(
            "karaoke",
            "dewidebug ${route.playable.item.id.value} $kind singer=$singer -> " +
                answer.inWords { "singer=${it.choice.file.singer} canSwitch=${it.choice.canSwitch}" },
        )
        val found = answer.orNull() ?: return null
        _withBothVersions.update { if (found.choice.canSwitch) it + route.song else it - route.song }
        val item = route.playable.item.copy(mediaUrl = found.choice.file.address, thumbnailUrl = found.song.picture)
        return PlayRoute.AudioStream(route.playable.copy(item = item), viaAudioOnlyUrl = route.soundOnly)
    }

    private fun keep(songs: List<KaraokeSong>) {
        held = clock() to songs
        choices.remember(songs.flatMapTo(mutableSetOf()) { it.names() })
    }

    private companion object {
        const val LIST_GOOD_FOR_MS = 5 * 60_000L
    }
}

private fun KaraokeSong.names() = listOf(KaraokeIds.id(id).value, "/${id.value}/", title.both, credit.both)

private fun FetchResult.asAnswer(): KaraokeAnswer<String> = when (this) {
    is FetchResult.Success -> KaraokeAnswer.Ok(body)
    is FetchResult.Failure -> KaraokeAnswer.No(
        if (httpStatus == null) KaraokeProblem.NO_ANSWER else KaraokeProblem.NOT_THERE,
    )
}

private fun <T> KaraokeAnswer<T>.inWords(ok: (T) -> String): String = when (this) {
    is KaraokeAnswer.Ok -> ok(value)
    is KaraokeAnswer.No -> "no: $why"
}
