package com.dewijones92.totum.ui.player

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.dewijones92.totum.R
import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.common.HttpUrl
import com.dewijones92.totum.data.transcript.Cue
import com.dewijones92.totum.data.transcript.TranscriptAvailability
import com.dewijones92.totum.data.transcript.TranscriptLoader
import com.dewijones92.totum.data.transcript.TranscriptResult
import com.dewijones92.totum.domain.FuzzyMatch
import com.dewijones92.totum.domain.MediaKind
import com.dewijones92.totum.playback.PlaybackState
import com.dewijones92.totum.ui.common.KeepWhenSettled
import com.dewijones92.totum.ui.common.LocalSpoilerShield
import com.dewijones92.totum.ui.common.RecentSearchChips
import com.dewijones92.totum.ui.common.SearchPill
import com.dewijones92.totum.ui.common.live
import com.dewijones92.totum.ui.common.rememberRecentSearches
import com.dewijones92.totum.ui.common.rememberResultHidden
import java.util.Locale

val LocalTranscripts = staticCompositionLocalOf<TranscriptLoader?> { null }
internal const val TRANSCRIPT_SEARCH_TAG = "transcriptSearch"
internal const val TRANSCRIPT_REVEAL_TAG = "transcriptReveal"

private val language: String get() = Locale.getDefault().language

@Composable
internal fun rememberHasTranscript(state: PlaybackState): Boolean {
    val loader = LocalTranscripts.current ?: return false
    val has by produceState(false, state.itemId, state.subtitles.size, state.kind) {
        value = false
        val saved = loader.savedAvailability(state.subtitles, language)
        val answer = when {
            saved.available -> saved
            state.kind == MediaKind.VIDEO -> loader.forVideoAvailability(state.subtitles, language)
            else -> state.showKey?.value?.let(HttpUrl::parse)
                ?.let { loader.episodeAvailability(state.itemId.value, it) }
                ?: TranscriptAvailability(false, "the episode names no feed (show ${state.showKey?.value})")
        }
        value = answer.available
        Diag.log(
            "transcript",
            "${state.itemId.value} (${state.kind}): tab ${if (answer.available) "shown" else "hidden"}: ${answer.why}"
        )
    }
    return has
}

@Composable
internal fun TranscriptSection(state: PlaybackState, onSeekTo: (SeekAsk) -> Unit) {
    val loader = LocalTranscripts.current ?: return
    if (rememberResultHidden(state)) {
        HiddenUntilWatched(state)
        return
    }
    val result by key(state.itemId) {
        produceState<TranscriptResult?>(null) {
            val saved = loader.savedAvailability(state.subtitles, language)
            value = when {
                saved.available -> loader.forSaved(state.itemId.value, state.subtitles, language)
                state.kind == MediaKind.VIDEO -> loader.forVideo(state.itemId.value, state.subtitles, language)
                else -> state.showKey?.value?.let(HttpUrl::parse)
                    ?.let { loader.forEpisode(state.itemId.value, it) }
                    ?: TranscriptResult.None("the episode names no feed")
            }
            Diag.log("transcript", "${state.itemId.value}: tab opened -> ${value?.let { it::class.simpleName }}")
        }
    }
    when (val shown = result) {
        null -> Text(stringResource(R.string.transcript_loading))
        is TranscriptResult.None -> Text(stringResource(R.string.transcript_none, shown.why))
        is TranscriptResult.Failed -> Text(stringResource(R.string.transcript_failed, shown.why))
        is TranscriptResult.Loaded -> {
            val positionMs = state.live().positionMs
            TranscriptDigestPanel(state, shown.cues, positionMs, onSeekTo)
            TranscriptLines(shown, positionMs, onSeekTo)
        }
    }
}

@Composable
private fun HiddenUntilWatched(state: PlaybackState) {
    val shield = LocalSpoilerShield.current
    Column(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(stringResource(R.string.spoiler_transcript_hidden))
        Button(
            onClick = {
                Diag.log(
                    "spoiler",
                    "${state.itemId.value}: transcript and digest shown by hand, title revealed with them"
                )
                shield?.reveal(state.itemId)
            },
            modifier = Modifier.testTag(TRANSCRIPT_REVEAL_TAG),
        ) { Text(stringResource(R.string.spoiler_transcript_show)) }
    }
}

@Composable
private fun TranscriptLines(transcript: TranscriptResult.Loaded, positionMs: Long, onSeekTo: (SeekAsk) -> Unit) {
    val cues = transcript.cues
    var query by remember { mutableStateOf("") }
    var match by remember(cues) { mutableIntStateOf(0) }
    val matches = remember(query, cues) { matchesOf(cues, query) }
    Column {
        Text(
            stringResource(R.string.transcript_from, transcript.from),
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        TranscriptSearch(
            query = query,
            onQuery = {
                query = it
                match = 0
            },
            match = match,
            matches = matches.size,
            onMatch = { match = it },
        )
        LinesThatFollow(
            cues,
            positionMs,
            follow = query.isBlank(),
            found = matches,
            focused = matches.getOrNull(match),
        ) {
            val detail = "line tapped, ${it + 1} of ${cues.size} [matchedSearch=${it in matches}]"
            onSeekTo(SeekAsk(SeekSource.TRANSCRIPT_LINE, cues[it].startMs, detail))
        }
    }
}

internal fun matchesOf(cues: List<Cue>, query: String): List<Int> {
    val parsed = FuzzyMatch.query(query)
    if (!parsed.hasTerms) return emptyList()
    return cues.indices.filter { FuzzyMatch.matches(parsed, FuzzyMatch.text(listOf(cues[it].text))) }
}

@Composable
private fun TranscriptSearch(
    query: String,
    onQuery: (String) -> Unit,
    match: Int,
    matches: Int,
    onMatch: (Int) -> Unit
) {
    val recents = rememberRecentSearches("transcript")
    KeepWhenSettled(recents, query, worthKeeping = matches > 0, why = "$matches line(s) found")
    Column {
        Row(verticalAlignment = Alignment.CenterVertically) {
            SearchPill(
                query = query,
                onQueryChange = onQuery,
                hint = stringResource(R.string.transcript_search),
                onSearchKey = { recents?.record(query, "the keyboard's search key") },
                modifier = Modifier.weight(1f).testTag(TRANSCRIPT_SEARCH_TAG),
                inset = 0.dp,
            )
            if (matches > 0) {
                Text(stringResource(R.string.transcript_match, match + 1, matches), Modifier.padding(horizontal = 8.dp))
                IconButton(onClick = { onMatch((match - 1 + matches) % matches) }) {
                    Icon(Icons.Filled.KeyboardArrowUp, stringResource(R.string.transcript_previous_match))
                }
                IconButton(onClick = { onMatch((match + 1) % matches) }) {
                    Icon(Icons.Filled.KeyboardArrowDown, stringResource(R.string.transcript_next_match))
                }
            }
        }
        if (query.isEmpty()) RecentSearchChips(recents, onPick = onQuery, Modifier.padding(top = 8.dp), inset = 0.dp)
    }
}
