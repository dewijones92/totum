package com.dewijones92.totum.ui.common

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ProgressIndicatorDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.dewijones92.totum.R
import com.dewijones92.totum.common.HttpUrl
import com.dewijones92.totum.playback.PlaybackState
import com.dewijones92.totum.playback.isLoading
import com.dewijones92.totum.playback.showsPause
import com.dewijones92.totum.queue.Starting
import com.dewijones92.totum.ui.cast.CastStrip
import com.dewijones92.totum.ui.cast.hasCastStrip
import com.dewijones92.totum.ui.player.DestinationBadge
import com.dewijones92.totum.ui.player.LocalPlayerDestination
import com.dewijones92.totum.ui.queue.icon

/**
 * Persistent now-playing bar shown above the bottom navigation whenever
 * something is queued — identical for podcast episodes and videos.
 */
@Composable
fun MiniPlayerBar(
    state: PlaybackState,
    onTogglePlayPause: () -> Unit,
    onExpand: () -> Unit,
    modifier: Modifier = Modifier,
    onSkipNext: (() -> Unit)? = null,
    starting: Starting? = null,
) {
    val live = LocalLivePosition.current
    val buffering = stringResource(R.string.buffering)
    var menuOpen by remember { mutableStateOf(false) }
    var showWhy by remember { mutableStateOf(false) }
    if (showWhy) WhyIsThisPlayingDialog(state, "mini player") { showWhy = false }
    val showsProgress = !liveNow(state.itemId, state.contentKind)
    NowPlayingBarFrame(
        onClick = onExpand,
        modifier = modifier,
        onLongClick = { menuOpen = true },
        strips = {
            val destination = LocalPlayerDestination.current
            if (destination != null) {
                DestinationBadge(destination, Modifier.padding(start = 10.dp, end = 10.dp, top = 8.dp))
            } else {
                CastStrip(state, Modifier.padding(start = 10.dp, end = 10.dp, top = 8.dp))
                NoSoundStrip(state, Modifier.padding(start = 10.dp, end = 10.dp, top = 8.dp))
                QueueStaysStrip(state, Modifier.padding(start = 10.dp, end = 10.dp, top = 8.dp))
            }
            PictureOfferStrip(Modifier.padding(start = 10.dp, end = 10.dp, top = 8.dp))
            if (starting == null) PlayGoesOnLine(state, Modifier.padding(start = 12.dp, end = 12.dp, top = 8.dp))
        },
        // Artwork, because this bar is the app's most-seen surface and a row of text
        // gives no sense of what is playing. The pillar glyph rides on the corner
        // rather than taking a slot of its own.
        artwork = { ArtworkWithPillarBadge(state) },
        text = { NowPlayingText(state, starting, modifier = it) },
        afterText = {
            WhyIsThisPlayingMenu(menuOpen, onDismiss = { menuOpen = false }, onAsk = { showWhy = true })
        },
        controls = {
            SwitchListeningButton("mini player", Modifier.size(COMPACT_BUTTON))
            ExploreToggle("mini player", Modifier.size(COMPACT_BUTTON))
            if (onSkipNext != null) SkipPreviousButton(Modifier.size(COMPACT_BUTTON))
            // The bar is where you spend most of the time, and it was the one
            // surface that showed nothing while stalled — so a stall here was
            // indistinguishable from the app simply having stopped.
            PlayPauseOrBuffering(state, starting != null, onTogglePlayPause, buffering)
            // Skip-next belongs here now the queue is the spine: reaching the next item
            // otherwise means opening the full player to press one button.
            onSkipNext?.let { skip ->
                IconButton(onClick = skip, modifier = Modifier.size(COMPACT_BUTTON)) {
                    Icon(Icons.Filled.SkipNext, contentDescription = stringResource(R.string.skip_to_next))
                }
            }
        },
        footer = {
            ActiveModesRow("mini player", onExpand, Modifier.padding(start = 12.dp, end = 12.dp, bottom = 6.dp))
        },
        progress = if (showsProgress) {
            { state.progressAt(live?.value) ?: 0f }
        } else {
            null
        },
    )
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun NowPlayingBarFrame(
    onClick: () -> Unit,
    artwork: @Composable () -> Unit,
    text: @Composable (Modifier) -> Unit,
    controls: @Composable RowScope.() -> Unit,
    progress: (() -> Float)?,
    modifier: Modifier = Modifier,
    onLongClick: (() -> Unit)? = null,
    strips: @Composable ColumnScope.() -> Unit = {},
    afterText: @Composable () -> Unit = {},
    footer: @Composable ColumnScope.() -> Unit = {},
    progressColor: Color? = null,
) {
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .combinedClickable(onClick = onClick, onLongClick = onLongClick),
        color = Color.Transparent,
    ) {
        Column {
            strips()
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.padding(start = 10.dp, end = 10.dp, top = 10.dp),
            ) {
                artwork()
                text(Modifier.weight(1f))
                afterText()
            }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceEvenly,
                modifier = Modifier.fillMaxWidth().padding(start = 6.dp, end = 6.dp, top = 4.dp, bottom = 6.dp),
                content = controls,
            )
            footer()
            // Hairline rather than the default indicator, which is thick enough to read as a
            // control you could drag. This is a status line, so it should whisper.
            if (progress != null) {
                LinearProgressIndicator(
                    progress = progress,
                    modifier = Modifier
                        .padding(horizontal = 16.dp)
                        .padding(bottom = 8.dp)
                        .fillMaxWidth()
                        .height(PROGRESS_HEIGHT)
                        .clip(CircleShape),
                    color = progressColor ?: ProgressIndicatorDefaults.linearColor,
                    trackColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                    gapSize = 0.dp,
                    drawStopIndicator = {},
                )
            }
        }
    }
}

@Composable
private fun PlayPauseOrBuffering(
    state: PlaybackState,
    starting: Boolean,
    onTogglePlayPause: () -> Unit,
    buffering: String,
) {
    if (state.isLoading(starting)) {
        CircularProgressIndicator(
            strokeWidth = 2.dp,
            modifier = Modifier
                .padding(horizontal = 16.dp)
                .size(20.dp)
                .semantics { contentDescription = buffering },
        )
    } else {
        FilledIconButton(
            onClick = onTogglePlayPause,
            colors = IconButtonDefaults.filledIconButtonColors(
                containerColor = MaterialTheme.colorScheme.primary,
                contentColor = MaterialTheme.colorScheme.onPrimary,
            ),
        ) {
            if (state.showsPause()) {
                Icon(Icons.Filled.Pause, contentDescription = stringResource(R.string.pause))
            } else {
                Icon(Icons.Filled.PlayArrow, contentDescription = stringResource(R.string.play))
            }
        }
    }
}

/** Artwork with the pillar glyph on its corner, so marking video-vs-podcast costs no width. */
@Composable
private fun ArtworkWithPillarBadge(state: PlaybackState) {
    ArtworkWithBadge(
        url = state.artworkUrl?.let(HttpUrl::parse),
        playing = state.isPlaying,
        glyph = LocalPlayerDestination.current?.kind?.icon()
            ?: shownAs(state.itemId, state.kind, state.contentKind).icon,
        durationLabel = state.lengthChipLabel(),
    )
}

@Composable
internal fun ArtworkWithBadge(
    url: HttpUrl?,
    playing: Boolean,
    glyph: ImageVector,
    modifier: Modifier = Modifier,
    blurred: Boolean = false,
    durationLabel: String? = null,
) {
    Box(modifier) {
        MediaThumbnail(
            url = url,
            contentDescription = null,
            modifier = Modifier.size(ARTWORK),
            shape = RoundedCornerShape(12.dp),
            durationLabel = durationLabel,
            blurred = blurred,
            lengthChip = LengthChipStyle.CompactAtTopStart,
        )
        Box(
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .size(PILLAR_BADGE)
                .background(dockColor(), CircleShape)
                .padding(BADGE_INSET),
            contentAlignment = Alignment.Center,
        ) {
            // Equaliser while playing, pillar glyph otherwise: the badge answers "what is this"
            // when stopped and "it is running" when not, which is the more useful thing at a
            // glance and costs no extra space.
            if (playing) {
                PlayingEqualiser(
                    playing = true,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.fillMaxSize(),
                )
            } else {
                Icon(
                    imageVector = glyph,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun NowPlayingText(state: PlaybackState, starting: Starting?, modifier: Modifier = Modifier) {
    Column(modifier = modifier.padding(start = 12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (starting == null) LiveBadge(state.itemId, state.contentKind, Modifier.padding(end = 6.dp))
            Text(
                text = starting?.title ?: state.title.wrappingAs(state.itemId),
                style = MaterialTheme.typography.titleSmall,
                modifier = Modifier.weight(1f, fill = false),
            )
        }
        if (starting == null && !state.hasCastStrip) DeviceMarkBadge(state.itemId, Modifier.padding(top = 2.dp))
        if (starting != null) {
            Text(
                text = stringResource(R.string.starting_play),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.testTag(STARTING_TAG),
            )
            return@Column
        }
        state.artist?.let { artist ->
            Text(
                text = artist,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
internal fun StartingBar(starting: Starting) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
    ) {
        Column(Modifier.weight(1f)) {
            Text(starting.title, style = MaterialTheme.typography.titleSmall)
            Text(
                text = stringResource(R.string.starting_play),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.testTag(STARTING_TAG),
            )
        }
        CircularProgressIndicator(strokeWidth = 2.dp, modifier = Modifier.size(20.dp))
    }
}

const val STARTING_TAG = "mini-player-starting"
private val COMPACT_BUTTON = 40.dp
private val ARTWORK = 48.dp
private val PILLAR_BADGE = 18.dp
private val BADGE_INSET = 3.dp
private val PROGRESS_HEIGHT = 3.dp
