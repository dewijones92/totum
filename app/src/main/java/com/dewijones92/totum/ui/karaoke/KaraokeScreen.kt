package com.dewijones92.totum.ui.karaoke

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.dewijones92.totum.R
import com.dewijones92.totum.data.queue.QueueGroup
import com.dewijones92.totum.di.AppContainer
import com.dewijones92.totum.domain.KaraokeIds
import com.dewijones92.totum.domain.MediaItem
import com.dewijones92.totum.domain.PlayableItem
import com.dewijones92.totum.karaoke.KaraokeAnswer
import com.dewijones92.totum.karaoke.KaraokeProblem
import com.dewijones92.totum.karaoke.KaraokeSong
import com.dewijones92.totum.operations.OperationEnd
import com.dewijones92.totum.operations.OperationKind
import com.dewijones92.totum.queue.RunFromRow
import com.dewijones92.totum.queue.playFromHere
import com.dewijones92.totum.ui.common.BackHeader
import com.dewijones92.totum.ui.common.MediaItemRow
import com.dewijones92.totum.ui.common.NameSort
import com.dewijones92.totum.ui.common.NamedListTools
import com.dewijones92.totum.ui.common.NamedListToolsActions
import com.dewijones92.totum.ui.common.applyTo
import com.dewijones92.totum.ui.common.namedListToolsField
import com.dewijones92.totum.ui.common.rememberNamedListTools
import com.dewijones92.totum.ui.common.rowFacts
import kotlinx.coroutines.launch

/** The songs of the owner's karaoke page. Tapping one plays it from there on, like any other list. */
@Composable
internal fun KaraokeScreen(container: AppContainer, onBack: () -> Unit, modifier: Modifier = Modifier) {
    val title = stringResource(R.string.karaoke_title)
    var attempt by remember { mutableIntStateOf(0) }
    var answer by remember { mutableStateOf<KaraokeAnswer<List<KaraokeSong>>?>(null) }
    val tools = rememberNamedListTools("karaoke")
    LaunchedEffect(attempt) { answer = readSongs(container, title) }
    val songs = remember(answer) { (answer as? KaraokeAnswer.Ok)?.value?.map(KaraokeSong::toPlayable).orEmpty() }
    Column(modifier.fillMaxSize()) {
        BackHeader(title, onBack) { if (songs.isNotEmpty()) NamedListToolsActions(tools, songs.size, SORTS) }
        when (val got = answer) {
            null -> Unit
            is KaraokeAnswer.No -> Notice(got.why.words) { attempt++ }
            is KaraokeAnswer.Ok -> if (songs.isEmpty()) {
                Notice(R.string.karaoke_empty) { attempt++ }
            } else {
                Songs(songs, tools) { item ->
                    container.applicationScope.launch {
                        val run = RunFromRow(songs, item.id, QueueGroup(KaraokeIds.SOURCE_NAME, title))
                        container.playbackQueue.playFromHere(container.placementChooser, "karaoke row", title, run)
                    }
                }
            }
        }
    }
}

private suspend fun readSongs(container: AppContainer, title: String): KaraokeAnswer<List<KaraokeSong>> {
    var answer: KaraokeAnswer<List<KaraokeSong>> = KaraokeAnswer.No(KaraokeProblem.NO_ANSWER)
    container.operations.track("karaoke", OperationKind.OPEN_PAGE, title) {
        answer = container.karaoke.songs()
        when (val got = answer) {
            is KaraokeAnswer.Ok -> OperationEnd.Done(got.value.size)
            is KaraokeAnswer.No -> OperationEnd.Failed(got.why.name)
        }
    }
    return answer
}

@Composable
private fun Songs(songs: List<PlayableItem>, tools: NamedListTools, onPlay: (MediaItem) -> Unit) {
    val shown = tools.applyTo(songs, title = { it.item.title }, fields = { listOf(it.item.title, it.item.author) })
    LazyColumn(Modifier.fillMaxWidth().testTag(KARAOKE_SONGS_TAG)) {
        namedListToolsField(tools, shown.size, songs.size)
        items(shown, key = { it.item.id.value }) { song ->
            MediaItemRow(
                item = song.item,
                subtitleLines = rowFacts(song.item, song.pillar),
                pillar = song.pillar,
                onPlay = { onPlay(song.item) },
            )
        }
    }
}

@Composable
private fun Notice(@StringRes words: Int, onRetry: () -> Unit) {
    Column(Modifier.padding(20.dp)) {
        Text(stringResource(words))
        TextButton(onClick = onRetry) { Text(stringResource(R.string.karaoke_retry)) }
    }
}

private val KaraokeProblem.words: Int
    @StringRes get() = when (this) {
        KaraokeProblem.NO_ADDRESS -> R.string.karaoke_no_address
        KaraokeProblem.NO_ANSWER -> R.string.karaoke_no_answer
        KaraokeProblem.NOT_THERE -> R.string.karaoke_not_there
        KaraokeProblem.NEWER_THAN_THIS_APP -> R.string.karaoke_newer
        KaraokeProblem.NOT_UNDERSTOOD, KaraokeProblem.SONG_IS_GONE, KaraokeProblem.NO_FILE_FOR_THIS ->
            R.string.karaoke_not_understood
    }

private val SORTS = listOf(NameSort.AS_LISTED, NameSort.TITLE)
const val KARAOKE_SONGS_TAG = "karaoke-songs"
