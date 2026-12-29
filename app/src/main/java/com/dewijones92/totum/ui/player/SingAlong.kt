package com.dewijones92.totum.ui.player

import androidx.compose.animation.core.withInfiniteAnimationFrameMillis
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.dewijones92.totum.R
import com.dewijones92.totum.data.words.SongWords
import com.dewijones92.totum.karaoke.SungLine
import com.dewijones92.totum.playback.PlaybackState
import com.dewijones92.totum.ui.common.live
import kotlinx.coroutines.launch

/** The words of the song that plays over the whole screen, with a colour that goes along with the singing (ADR 321). */
@Composable
internal fun SingAlongScreen(controls: PlayerSurfaceControls, onClose: () -> Unit, transport: @Composable () -> Unit) {
    val state = controls.state
    val source = LocalPlayerLinks.current.lyrics?.takeIf { it.itemId == state.itemId }
    var asks by remember(state.itemId) { mutableIntStateOf(0) }
    var now by remember(state.itemId) { mutableStateOf<LyricsState>(LyricsState.Loading) }
    var askedWith by remember(state.itemId) { mutableStateOf<Long?>(null) }
    LaunchedEffect(state.itemId, source == null, asks) {
        now = LyricsState.Loading
        askedWith = state.durationMs
        now = source?.load(askedWith) ?: LyricsState.None()
    }
    AskAgainWithTheLength(now, askedWith, state.durationMs) { asks++ }
    val scope = rememberCoroutineScope()
    val startsAtMs by source.startsAt()
    val lines = remember(now, startsAtMs) { now.toSing(startsAtMs) }
    var controlsShown by remember { mutableStateOf(true) }
    AutoHideControls(controlsShown, playing = state.isPlaying && lines != null, held = false) { controlsShown = false }
    Box(Modifier.fillMaxSize().safeDrawingPadding()) {
        TapForControls { controlsShown = !controlsShown }
        if (lines != null) {
            FollowedLines(lines, state)
        } else {
            val onNone: () -> Unit = {
                scope.launch {
                    source?.chooseNone(state.durationMs)
                    asks++
                }
            }
            WordsThatDoNotFollow(now, onAgain = { asks++ }, onNone = onNone) { taken ->
                scope.launch {
                    source?.choose(taken, state.durationMs)
                    asks++
                }
            }
        }
        if (controlsShown || lines == null) SingAlongControls(controls, onClose, transport)
    }
}

/** Under the words and not around them, so that a screen reader reads each line by itself. */
@Composable
private fun BoxScope.TapForControls(onTap: () -> Unit) {
    val label = stringResource(R.string.locked_show_controls)
    Box(
        Modifier
            .matchParentSize()
            .testTag(SING_ALONG_TAG)
            .semantics { contentDescription = label }
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = onTap),
    )
}

@Composable
private fun FollowedLines(lines: List<SungLine>, state: PlaybackState) {
    val clock = remember { SongClock() }
    val place = remember(lines) { SungPlace(lines) }
    KeepPlace(state, clock, place)
    SungLines(lines, place, Modifier.fillMaxSize().padding(horizontal = 24.dp, vertical = 8.dp))
}

/** Draws nothing, so that a report of the player redraws nothing else. The frames are only asked for while it plays. */
@Composable
private fun KeepPlace(state: PlaybackState, clock: SongClock, place: SungPlace) {
    val live = state.live()
    LaunchedEffect(live.positionMs, state.isPlaying, state.speed, place) {
        clock.told(live.positionMs, state.isPlaying, state.speed)
        place.at(clock.positionMs)
    }
    LaunchedEffect(state.isPlaying, place) {
        while (state.isPlaying) withInfiniteAnimationFrameMillis { place.at(clock.positionMs) }
    }
}

@Composable
private fun WordsThatDoNotFollow(
    now: LyricsState,
    onAgain: () -> Unit,
    onNone: () -> Unit,
    onTake: (SongWords) -> Unit,
) {
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 24.dp, vertical = 72.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        when (now) {
            is LyricsState.Ask -> AskWhichWords(now.among, onTake, onNone)
            is LyricsState.Failed -> {
                LyricsNote(stringResource(R.string.lyrics_failed), onAgain)
                OthersToChoose(now.others, onTake)
            }
            is LyricsState.Shown -> {
                LyricsNote(stringResource(R.string.sing_along_no_times), null)
                PlainWords(now.lyrics)
                OthersToChoose(now.others, onTake)
            }
            is LyricsState.None -> {
                LyricsNote(stringResource(R.string.lyrics_none), null)
                OthersToChoose(now.others, onTake)
            }
            else -> LyricsNote(stringResource(R.string.lyrics_loading), null)
        }
    }
}

@Composable
private fun BoxScope.SingAlongControls(
    controls: PlayerSurfaceControls,
    onClose: () -> Unit,
    transport: @Composable () -> Unit,
) {
    Surface(Modifier.align(Alignment.TopCenter).fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onClose) {
                Icon(Icons.Filled.Close, contentDescription = stringResource(R.string.sing_along_close))
            }
            Text(controls.state.title, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
            controls.toggles.singer?.let { singer ->
                FilterChip(
                    selected = singer.on,
                    onClick = { singer.onSet(!singer.on) },
                    label = { Text(stringResource(R.string.karaoke_singer)) },
                    modifier = Modifier.padding(horizontal = 12.dp),
                )
            }
        }
    }
    Surface(Modifier.align(Alignment.BottomCenter).fillMaxWidth()) {
        Column(Modifier.padding(horizontal = 16.dp)) {
            SeekBar(controls.state, controls.onSeekTo)
            transport()
        }
    }
}

internal const val SING_ALONG_TAG = "sing-along"
