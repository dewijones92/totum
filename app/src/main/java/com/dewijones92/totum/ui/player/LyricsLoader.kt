package com.dewijones92.totum.ui.player

import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.common.youTubeVideoId
import com.dewijones92.totum.common.youTubeWatchUrl
import com.dewijones92.totum.data.words.SongAsked
import com.dewijones92.totum.data.words.SongWords
import com.dewijones92.totum.data.words.SongWordsFinder
import com.dewijones92.totum.data.words.WordsShown
import com.dewijones92.totum.domain.KaraokeSongId
import com.dewijones92.totum.domain.MediaContentKind
import com.dewijones92.totum.domain.MediaItem
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.karaokeSong
import com.dewijones92.totum.innertube.music.Lyrics
import com.dewijones92.totum.innertube.music.MusicResult
import com.dewijones92.totum.innertube.music.YouTubeMusicCatalogue
import com.dewijones92.totum.karaoke.Karaoke
import com.dewijones92.totum.karaoke.KaraokeAnswer
import com.dewijones92.totum.karaoke.SungLine
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf

internal sealed interface LyricsState {
    data object Closed : LyricsState
    data object Loading : LyricsState
    data class Timed(val shown: WordsShown.Shown) : LyricsState

    /** Of a song of the karaoke page: a time for each syllable from where the song starts, and nothing to choose. */
    data class Sung(val lines: List<SungLine>) : LyricsState

    /** Several fit by name and none by length, so a person says which. */
    data class Ask(val among: List<SongWords>) : LyricsState

    /** In the last three, [others] have times but are of a recording of quite another length: only offered. */
    data class Shown(val lyrics: Lyrics, val others: List<SongWords> = emptyList()) : LyricsState
    data class None(val others: List<SongWords> = emptyList()) : LyricsState
    data class Failed(val detail: String, val others: List<SongWords> = emptyList()) : LyricsState
}

/** Where the words of one item come from. */
internal interface LyricsSource {
    val itemId: MediaItemId

    /** Where the song starts in the file that plays; it changes when another file takes over. */
    val startsAtMs: Flow<Long> get() = AT_ONCE

    suspend fun load(lengthMs: Long?): LyricsState
    suspend fun choose(taken: SongWords, lengthMs: Long?) = Unit
    suspend fun chooseNone(lengthMs: Long?) = Unit
    suspend fun nudge(shown: WordsShown.Shown, lengthMs: Long?) = Unit
}

private val AT_ONCE = flowOf(0L)

/** Words with their times first, because they can follow the song; else YouTube Music's text; else any text. */
internal class LyricsLoader(
    private val item: MediaItem,
    private val catalogue: YouTubeMusicCatalogue,
    private val words: SongWordsFinder?,
) : LyricsSource {
    override val itemId: MediaItemId = item.id
    private val videoId = item.mediaUrl?.youTubeVideoId() ?: item.id.value.takeIf { youTubeWatchUrl(it) != null }

    override suspend fun load(lengthMs: Long?): LyricsState {
        val found = words?.find(song(lengthMs))
        val state = when {
            found is WordsShown.Ask -> LyricsState.Ask(found.among)
            found is WordsShown.Shown && found.words.isTimed -> LyricsState.Timed(found)
            else -> withoutTimes(found)
        }
        Diag.log("music", "lyrics ${item.id.value}: ${state.described()}")
        return state
    }

    override suspend fun choose(taken: SongWords, lengthMs: Long?) {
        words?.choose(song(lengthMs), taken)
    }

    override suspend fun chooseNone(lengthMs: Long?) {
        words?.chooseNone(song(lengthMs))
    }

    override suspend fun nudge(shown: WordsShown.Shown, lengthMs: Long?) {
        words?.nudge(song(lengthMs), shown.words, shown.nudgeMs)
    }

    private fun song(lengthMs: Long?) =
        SongAsked(item.title, item.author.orEmpty(), lengthMs ?: item.duration?.inWholeMilliseconds)

    private suspend fun withoutTimes(found: WordsShown?): LyricsState {
        val asked = videoId?.let { catalogue.lyrics(it) }
        val theirs = (asked as? MusicResult.Success)?.value
        val plain = (found as? WordsShown.Shown)?.words?.plain
        val others = when (found) {
            is WordsShown.Shown -> found.others
            is WordsShown.Nothing -> found.others
            else -> emptyList()
        }
        return when {
            theirs != null -> LyricsState.Shown(theirs, others)
            plain != null -> LyricsState.Shown(Lyrics(plain, source = null), others)
            asked is MusicResult.Failure -> LyricsState.Failed(asked.detail, others)
            found is WordsShown.Failed -> LyricsState.Failed(found.detail)
            else -> LyricsState.None(others)
        }
    }
}

/** A song of the owner's karaoke page is private, so only that page is asked for its words. */
private class PageLyrics(
    override val itemId: MediaItemId,
    private val song: KaraokeSongId,
    private val page: Karaoke,
) : LyricsSource {
    override val startsAtMs: Flow<Long> = page.startsAtMs(song)

    override suspend fun load(lengthMs: Long?): LyricsState =
        when (val answer = page.words(song)) {
            is KaraokeAnswer.Ok -> if (answer.value.isEmpty()) LyricsState.None() else LyricsState.Sung(answer.value)
            is KaraokeAnswer.No -> LyricsState.Failed(answer.why.name)
        }
}

internal fun lyricsFor(
    item: MediaItem,
    catalogue: YouTubeMusicCatalogue,
    words: SongWordsFinder?,
    page: Karaoke?,
): LyricsSource? {
    val song = item.karaokeSong
    return when {
        song != null -> page?.let { PageLyrics(item.id, song, it) }
        item.contentKind == MediaContentKind.MUSIC -> LyricsLoader(item, catalogue, words)
        else -> null
    }
}

/** The words that can be sung along to, with a time for each line at least. The page's are moved by [startsAtMs]. */
internal fun LyricsState.toSing(startsAtMs: Long): List<SungLine>? = when (this) {
    is LyricsState.Sung -> lines.map { it.later(startsAtMs) }
    is LyricsState.Timed -> shown.words.lines.map { SungLine.allAtOnce(it.text, it.startMs + shown.nudgeMs) }
    else -> null
}

private fun LyricsState.described(): String = when (this) {
    is LyricsState.Timed -> "${shown.words.lines.size} timed lines, ${shown.others.size} other(s)"
    is LyricsState.Sung -> "${lines.size} lines of the page"
    is LyricsState.Ask -> "${among.size} to choose from"
    is LyricsState.Shown -> "${lyrics.text.lines().size} lines, source=${lyrics.source ?: "unstated"}, " +
        "${others.size} other(s) with times"
    is LyricsState.None -> "none that fit, ${others.size} other(s) with times"
    is LyricsState.Failed -> "failed: $detail, ${others.size} other(s) with times"
    LyricsState.Closed, LyricsState.Loading -> toString()
}
