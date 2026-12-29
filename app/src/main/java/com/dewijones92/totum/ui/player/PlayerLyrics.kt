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
import com.dewijones92.totum.data.transcript.Cue
import com.dewijones92.totum.data.words.SongWords
import com.dewijones92.totum.data.words.WordsShown
import com.dewijones92.totum.innertube.music.Lyrics
import com.dewijones92.totum.playback.PlaybackState
import com.dewijones92.totum.ui.common.live
import kotlinx.coroutines.launch
import kotlin.math.abs

@Composable
internal fun LyricsSection(state: PlaybackState, onSeekTo: (SeekAsk) -> Unit, onSing: (() -> Unit)? = null) {
    val loader = LocalPlayerLinks.current.lyrics ?: return
    var now by remember(state.itemId) { mutableStateOf<LyricsState>(LyricsState.Closed) }
    var askedWith by remember(state.itemId) { mutableStateOf<Long?>(null) }
    LaunchedEffect(state.itemId, now == LyricsState.Loading) {
        if (now == LyricsState.Loading) {
            askedWith = state.durationMs
            now = loader.load(askedWith)
        }
    }
    AskAgainWithTheLength(now, askedWith, state.durationMs) { now = LyricsState.Loading }
    val startsAtMs by loader.startsAt()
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
        if (onSing != null) {
            TextButton(onClick = onSing) { Text(stringResource(R.string.sing_along)) }
        }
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
            is LyricsState.Ask -> AskWhichWords(shown.among, take) {
                scope.launch {
                    loader.chooseNone(state.durationMs)
                    now = LyricsState.Loading
                }
            }
            is LyricsState.Timed -> TimedWords(shown.shown, state, onSeekTo, take) { nudged ->
                now = LyricsState.Timed(nudged)
                scope.launch { loader.nudge(nudged, state.durationMs) }
            }
            is LyricsState.Shown -> {
                PlainWords(shown.lyrics)
                OthersToChoose(shown.others, take)
            }
            is LyricsState.Sung -> {
                val cues = remember(shown) { shown.lines.map { Cue(it.startMs, it.endMs, it.text) } }
                LinesOfTheSong(cues, nudgeMs = startsAtMs, state, onSeekTo)
            }
        }
        if (now.canBeHidden()) {
            Spacer(Modifier.height(4.dp))
            LyricsNote(stringResource(R.string.lyrics_hide)) { now = LyricsState.Closed }
        }
    }
}

private fun LyricsState.canBeHidden(): Boolean = when (this) {
    is LyricsState.Shown, is LyricsState.Timed, is LyricsState.Sung, is LyricsState.Ask -> true
    LyricsState.Closed, LyricsState.Loading, is LyricsState.None, is LyricsState.Failed -> false
}

@Composable
internal fun PlainWords(lyrics: Lyrics) {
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
    LinesOfTheSong(shown.words.lines, shown.nudgeMs, state, onSeekTo)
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
internal fun OthersToChoose(others: List<SongWords>, onTake: (SongWords) -> Unit) {
    if (others.isNotEmpty()) WordsToChoose(R.string.lyrics_others, others, onTake)
}

/** The only part that is drawn again as the song goes on. */
@Composable
private fun LinesOfTheSong(lines: List<Cue>, nudgeMs: Long, state: PlaybackState, onSeekTo: (SeekAsk) -> Unit) {
    LinesThatFollow(lines, state.live().positionMs - nudgeMs) {
        val toMs = (lines[it].startMs + nudgeMs).coerceAtLeast(0)
        onSeekTo(SeekAsk(SeekSource.SONG_LINE, toMs, "line ${it + 1} of ${lines.size}, nudged $nudgeMs ms"))
    }
}

@Composable
private fun nudged(byMs: Long): String {
    val seconds = "%.1f".format(LocalConfiguration.current.locales[0], abs(byMs) / MS_PER_SECOND)
    return stringResource(if (byMs > 0) R.string.lyrics_nudged_later else R.string.lyrics_nudged_sooner, seconds)
}

@Composable
internal fun AskWhichWords(among: List<SongWords>, onTake: (SongWords) -> Unit, onNone: () -> Unit) {
    WordsToChoose(R.string.lyrics_ask, among, onTake)
    TextButton(onClick = onNone) { Text(stringResource(R.string.lyrics_ask_none)) }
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
internal fun LyricsNote(text: String, onClick: (() -> Unit)?) {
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
