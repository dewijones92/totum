package com.dewijones92.totum.ui.player

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.dewijones92.totum.R
import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.common.youTubeVideoId
import com.dewijones92.totum.common.youTubeWatchUrl
import com.dewijones92.totum.data.words.SongAsked
import com.dewijones92.totum.data.words.SongWords
import com.dewijones92.totum.data.words.SongWordsFinder
import com.dewijones92.totum.data.words.WordsShown
import com.dewijones92.totum.domain.MediaContentKind
import com.dewijones92.totum.domain.MediaItem
import com.dewijones92.totum.domain.isKaraoke
import com.dewijones92.totum.innertube.music.Lyrics
import com.dewijones92.totum.innertube.music.MusicResult
import com.dewijones92.totum.innertube.music.YouTubeMusicCatalogue
import com.dewijones92.totum.playback.PlaybackState
import com.dewijones92.totum.ui.common.live
import kotlinx.coroutines.launch
import kotlin.math.abs

internal sealed interface LyricsState {
    data object Closed : LyricsState
    data object Loading : LyricsState
    data class Timed(val shown: WordsShown.Shown) : LyricsState

    /** Several fit by name and none by length, so a person says which. */
    data class Ask(val among: List<SongWords>) : LyricsState

    /** In the last three, [others] have times but are of a recording of quite another length: only offered. */
    data class Shown(val lyrics: Lyrics, val others: List<SongWords> = emptyList()) : LyricsState
    data class None(val others: List<SongWords> = emptyList()) : LyricsState
    data class Failed(val detail: String, val others: List<SongWords> = emptyList()) : LyricsState
}

/** Words with their times first, because they can follow the song; else YouTube Music's text; else any text. */
internal class LyricsLoader(
    private val item: MediaItem,
    private val catalogue: YouTubeMusicCatalogue,
    private val words: SongWordsFinder?,
) {
    private val videoId = item.mediaUrl?.youTubeVideoId() ?: item.id.value.takeIf { youTubeWatchUrl(it) != null }

    suspend fun load(lengthMs: Long?): LyricsState {
        val found = words?.find(song(lengthMs))
        val state = when {
            found is WordsShown.Ask -> LyricsState.Ask(found.among)
            found is WordsShown.Shown && found.words.isTimed -> LyricsState.Timed(found)
            else -> withoutTimes(found)
        }
        Diag.log("music", "lyrics ${item.id.value}: ${state.described()}")
        return state
    }

    suspend fun choose(taken: SongWords, lengthMs: Long?) {
        words?.choose(song(lengthMs), taken)
    }

    suspend fun chooseNone(lengthMs: Long?) {
        words?.chooseNone(song(lengthMs))
    }

    suspend fun nudge(shown: WordsShown.Shown, lengthMs: Long?) {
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

/** A song of the owner's karaoke page is private and has its words in the picture, so nobody is asked about it. */
internal fun lyricsFor(item: MediaItem, catalogue: YouTubeMusicCatalogue, words: SongWordsFinder?): LyricsLoader? =
    item.takeIf { it.contentKind == MediaContentKind.MUSIC && !it.isKaraoke }
        ?.let { LyricsLoader(it, catalogue, words) }

private fun LyricsState.described(): String = when (this) {
    is LyricsState.Timed -> "${shown.words.lines.size} timed lines, ${shown.others.size} other(s)"
    is LyricsState.Ask -> "${among.size} to choose from"
    is LyricsState.Shown -> "${lyrics.text.lines().size} lines, source=${lyrics.source ?: "unstated"}, " +
        "${others.size} other(s) with times"
    is LyricsState.None -> "none that fit, ${others.size} other(s) with times"
    is LyricsState.Failed -> "failed: $detail, ${others.size} other(s) with times"
    LyricsState.Closed, LyricsState.Loading -> toString()
}

@Composable
internal fun LyricsSection(state: PlaybackState, onSeekTo: (SeekAsk) -> Unit) {
    val loader = LocalPlayerLinks.current.lyrics ?: return
    var now by remember(state.itemId) { mutableStateOf<LyricsState>(LyricsState.Closed) }
    LaunchedEffect(state.itemId, now == LyricsState.Loading) {
        if (now == LyricsState.Loading) now = loader.load(state.durationMs)
    }
    val scope = rememberCoroutineScope()
    val open = { now = LyricsState.Loading }
    val take: (SongWords) -> Unit = {
        scope.launch {
            loader.choose(it, state.durationMs)
            now = LyricsState.Loading
        }
    }
    Column(modifier = Modifier.fillMaxWidth().testTag(PLAYER_LYRICS_TAG)) {
        Spacer(Modifier.height(24.dp))
        Text(stringResource(R.string.lyrics_title), style = MaterialTheme.typography.titleLarge)
        Spacer(Modifier.height(8.dp))
        when (val shown = now) {
            LyricsState.Closed -> LyricsNote(stringResource(R.string.lyrics_show), open)
            LyricsState.Loading -> LyricsNote(stringResource(R.string.lyrics_loading), null)
            is LyricsState.None -> {
                LyricsNote(stringResource(R.string.lyrics_none), null)
                OthersToChoose(shown.others, take)
            }
            is LyricsState.Failed -> {
                LyricsNote(stringResource(R.string.lyrics_failed), open)
                OthersToChoose(shown.others, take)
            }
            is LyricsState.Ask -> {
                WordsToChoose(R.string.lyrics_ask, shown.among, take)
                TextButton(
                    onClick = {
                        scope.launch {
                            loader.chooseNone(state.durationMs)
                            now = LyricsState.Loading
                        }
                    },
                ) { Text(stringResource(R.string.lyrics_ask_none)) }
            }
            is LyricsState.Timed -> TimedWords(shown.shown, state, onSeekTo, take) { nudged ->
                now = LyricsState.Timed(nudged)
                scope.launch { loader.nudge(nudged, state.durationMs) }
            }
            is LyricsState.Shown -> {
                PlainWords(shown.lyrics)
                OthersToChoose(shown.others, take)
            }
        }
        if (now is LyricsState.Shown || now is LyricsState.Timed || now is LyricsState.Ask) {
            Spacer(Modifier.height(4.dp))
            LyricsNote(stringResource(R.string.lyrics_hide)) { now = LyricsState.Closed }
        }
    }
}

@Composable
private fun PlainWords(lyrics: Lyrics) {
    Text(text = lyrics.text, style = MaterialTheme.typography.bodyLarge)
    lyrics.source?.let { WhoseWords(it) }
}

@Composable
private fun WhoseWords(text: String) = Text(
    text,
    style = MaterialTheme.typography.labelMedium,
    color = MaterialTheme.colorScheme.onSurfaceVariant,
    modifier = Modifier.padding(top = 8.dp),
)

@Composable
private fun TimedWords(
    shown: WordsShown.Shown,
    state: PlaybackState,
    onSeekTo: (SeekAsk) -> Unit,
    onTake: (SongWords) -> Unit,
    onNudge: (WordsShown.Shown) -> Unit,
) {
    var wrong by remember(shown.words.id) { mutableStateOf(false) }
    LinesOfTheSong(shown, state, onSeekTo)
    WhoseWords(stringResource(R.string.lyrics_from_lrclib))
    FlowRow(Modifier.fillMaxWidth()) {
        TextButton(onClick = { onNudge(shown.copy(nudgeMs = shown.nudgeMs - NUDGE_MS)) }) {
            Text(stringResource(R.string.lyrics_sooner))
        }
        TextButton(onClick = { onNudge(shown.copy(nudgeMs = shown.nudgeMs + NUDGE_MS)) }) {
            Text(stringResource(R.string.lyrics_later))
        }
        if (shown.others.isNotEmpty() && !wrong) {
            TextButton(onClick = { wrong = true }) { Text(stringResource(R.string.lyrics_wrong)) }
        }
    }
    if (shown.nudgeMs != 0L) WhoseWords(nudged(shown.nudgeMs))
    if (wrong) OthersToChoose(shown.others, onTake)
}

@Composable
private fun OthersToChoose(others: List<SongWords>, onTake: (SongWords) -> Unit) {
    if (others.isNotEmpty()) WordsToChoose(R.string.lyrics_others, others, onTake)
}

/** The only part that is drawn again as the song goes on. */
@Composable
private fun LinesOfTheSong(shown: WordsShown.Shown, state: PlaybackState, onSeekTo: (SeekAsk) -> Unit) {
    val lines = shown.words.lines
    LinesThatFollow(lines, state.live().positionMs - shown.nudgeMs) {
        val toMs = (lines[it].startMs + shown.nudgeMs).coerceAtLeast(0)
        onSeekTo(SeekAsk(SeekSource.SONG_LINE, toMs, "line ${it + 1} of ${lines.size}, nudged ${shown.nudgeMs} ms"))
    }
}

@Composable
private fun nudged(byMs: Long): String {
    val seconds = "%.1f".format(LocalConfiguration.current.locales[0], abs(byMs) / MS_PER_SECOND)
    return stringResource(if (byMs > 0) R.string.lyrics_nudged_later else R.string.lyrics_nudged_sooner, seconds)
}

@Composable
private fun WordsToChoose(question: Int, among: List<SongWords>, onTake: (SongWords) -> Unit) {
    Text(stringResource(question), style = MaterialTheme.typography.bodyLarge)
    among.forEach { words ->
        val from = listOfNotNull(words.title, words.artist, words.album, words.lengthMs?.let(::formatTime))
        TextButton(onClick = { onTake(words) }, modifier = Modifier.testTag(LYRICS_CHOICE_TAG)) {
            Text(from.joinToString(" · "))
        }
    }
}

@Composable
private fun LyricsNote(text: String, onClick: (() -> Unit)?) {
    Text(
        text = text,
        style = MaterialTheme.typography.labelLarge,
        color = if (onClick != null) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = onClick?.let { Modifier.clickable(onClick = it) } ?: Modifier,
    )
}

internal const val PLAYER_LYRICS_TAG = "player-lyrics"
internal const val LYRICS_CHOICE_TAG = "lyrics-choice"
private const val NUDGE_MS = 100L
private const val MS_PER_SECOND = 1_000.0
