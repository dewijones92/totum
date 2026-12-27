package com.dewijones92.totum.ui.shorts

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.pager.VerticalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import com.dewijones92.totum.R
import com.dewijones92.totum.data.queue.QueueGroup
import com.dewijones92.totum.di.AppContainer
import com.dewijones92.totum.domain.ChosenWay
import com.dewijones92.totum.domain.MediaItem
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.PlayHandle
import com.dewijones92.totum.domain.PlayReason
import com.dewijones92.totum.domain.PlayableItem
import com.dewijones92.totum.domain.ReelStart
import com.dewijones92.totum.domain.titleOf
import com.dewijones92.totum.playback.PlaybackState
import com.dewijones92.totum.queue.PlaybackQueue
import com.dewijones92.totum.ui.common.ItemActionSheet
import com.dewijones92.totum.ui.common.KeepScreenOnForVideo
import com.dewijones92.totum.ui.common.LocalItemShield
import com.dewijones92.totum.ui.common.VideoSurface
import com.dewijones92.totum.ui.common.rememberField
import com.dewijones92.totum.ui.common.rememberTelling

/**
 * A full-screen vertical Shorts reel: swipe up/down between shorts, each playing
 * through the one shared player (resolved just-in-time when it settles), tap to
 * play/pause. A finished short rolls on to the next. Uses the same playback
 * session as everything else, so closing the reel keeps it playing in the mini
 * player.
 */
@androidx.annotation.OptIn(UnstableApi::class)
@Composable
fun ShortsReelScreen(
    container: AppContainer,
    /**
     * The Shorts to page through AND which one to open on — together, because they are one answer.
     * Tapping a Short in the feed opens the reel THERE, with the ones above it still behind you,
     * rather than the reel pretending your feed started at the item you touched.
     */
    reel: ReelStart,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val shorts = reel.shorts
    BackHandler(onBack = onBack)
    if (shorts.isEmpty()) {
        ShortsEmpty(onBack, modifier)
        return
    }
    val playback = container.playbackController
    val queue = container.playbackQueue
    // The container's answer, not `mode == AUDIO`: that is false on AUTO -- the default -- however
    // metered the connection is, so on mobile data this reel offered "Listen only" while already
    // listening. Recomposes with the settings it depends on.
    val settings = container.appPreferences.settings.collectAsStateWithLifecycle().value
    val there = playback.playsOn.collectAsStateWithLifecycle().value
    val listenOn = queue.pictureRule.listenOnDevice.collectAsStateWithLifecycle().value
    val audioMode = remember(settings, there, listenOn) { container.listeningNow }
    val telling = rememberTelling()
    val kept = stringResource(R.string.watching_this_one)
    val shortsRun = stringResource(R.string.shorts_title)
    // Say so once per reel, so forcing video here never looks like the mode changed.
    LaunchedEffect(audioMode) {
        if (audioMode) telling.wentWell(kept, "shorts")
    }
    val state by playback.rememberField { it?.let(::ReelPlayback) }
    val openOn = reel.index.coerceIn(0, (shorts.size - 1).coerceAtLeast(0))
    val pager = rememberPagerState(initialPage = openOn) { shorts.size }

    ReelQueueBinding(shorts, state, pager, queue, runTitle = shortsRun)
    KeepScreenOnForVideo(
        playing = state?.let { it.hasVideo && it.isPlaying } == true,
        fullscreen = true,
        where = "the Shorts reel",
    )

    Surface(color = Color.Black, modifier = modifier.fillMaxSize()) {
        VerticalPager(state = pager, modifier = Modifier.fillMaxSize()) { page ->
            ShortPage(
                short = shorts[page],
                player = playback.player,
                isCurrent = page == pager.currentPage,
                state = state,
                onTogglePlayPause = playback::togglePlayPause,
            )
        }
        IconButton(
            onClick = onBack,
            modifier = Modifier
                .statusBarsPadding()
                .padding(8.dp),
        ) {
            Icon(Icons.Filled.Close, contentDescription = stringResource(R.string.close), tint = Color.White)
        }
    }
}

/**
 * Keeps the reel and the queue agreeing, in both directions.
 *
 * The run is enqueued once so that a short can be advanced past by the app-scoped advancer
 * exactly like any other item — including with the screen off. Queueing one short at a time
 * (the old behaviour) meant the next one did not exist yet at the moment the current one
 * ended, which is why the reel needed its own advance and a suppression flag. Neither
 * survives: shorts are treated equally.
 */
@Composable
private fun ReelQueueBinding(
    shorts: List<MediaItem>,
    state: ReelPlayback?,
    pager: PagerState,
    queue: PlaybackQueue,
    runTitle: String,
) {
    var opening by remember { mutableStateOf(true) }
    LaunchedEffect(shorts) {
        val run = shorts.mapNotNull { short ->
            short.mediaUrl?.let { PlayableItem(short, PlayHandle.Video(it)) }
        }
        if (run.isEmpty()) return@LaunchedEffect
        queue.playAll(
            run,
            QueueGroup(id = "shorts:${shorts.firstOrNull()?.id?.value.orEmpty()}", title = runTitle),
            byYou = false,
            endsRepeatOne = opening,
            reason = PlayReason.Chosen(ChosenWay.SHORTS_REEL),
            local = true,
        )
        opening = false
    }

    // A Shorts reel is inherently visual: show the picture even in audio mode, for these
    // items only. The mode itself is left alone (and said so, by the toast).
    LaunchedEffect(state?.itemId) {
        val id = state?.itemId ?: return@LaunchedEffect
        if (!state.hasVideo && shorts.any { it.id == id }) queue.switchCurrentMode(id, forceVideo = true)
    }

    // Swiping picks a short: move the queue cursor rather than playing outside the queue, so
    // the run stays intact and advancing still knows what follows.
    LaunchedEffect(pager.settledPage) {
        val wanted = shorts.getOrNull(pager.settledPage) ?: return@LaunchedEffect
        if (state?.itemId == wanted.id) return@LaunchedEffect
        queue.state.value.entries
            .indexOfFirst { it.item.item.id == wanted.id }
            .takeIf { it >= 0 }
            ?.let { queue.jumpTo(it, byYou = false, reason = PlayReason.Chosen(ChosenWay.SHORTS_REEL)) }
    }

    // ...and the reverse: when something else advances the queue — a short ending in a pocket
    // — the pager follows what is playing rather than the two disagreeing.
    LaunchedEffect(state?.itemId) {
        val playing = state?.itemId ?: return@LaunchedEffect
        shorts.indexOfFirst { it.id == playing }
            .takeIf { it >= 0 && it != pager.currentPage }
            ?.let { pager.animateScrollToPage(it) }
    }
}

/** One reel page: the short's video (only bound on the current page), a buffering spinner, and its title. */
@OptIn(ExperimentalFoundationApi::class)
@androidx.annotation.OptIn(UnstableApi::class)
@Composable
private fun ShortPage(
    short: MediaItem,
    player: Player?,
    isCurrent: Boolean,
    state: ReelPlayback?,
    onTogglePlayPause: () -> Unit,
) {
    var showSheet by remember { mutableStateOf(false) }
    if (showSheet) ItemActionSheet(short, onDismiss = { showSheet = false })
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
            .combinedClickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onTogglePlayPause,
                // A short is a video like any other, so it offers the same actions as a
                // row does. This surface had none at all, purely because it is not a list.
                onLongClick = { showSheet = true },
            ),
        contentAlignment = Alignment.Center,
    ) {
        if (isCurrent && player != null && state?.hasVideo == true) {
            VideoSurface(player = player, modifier = Modifier.fillMaxSize())
        }
        if (isCurrent && state?.isBuffering == true) {
            CircularProgressIndicator(color = Color.White)
        }
        // A scrim under the title, which it did not need while titles capped at two lines and does
        // now: a hashtag-stuffed Shorts title wraps to four or five, so white text was sitting over
        // a third of the picture with nothing behind it and no guarantee the frame was dark.
        //
        // The text sits on a FLAT scrim, with a fixed ramp above it — not on a gradient stretched
        // across its own bounds.
        //
        // Two versions got this wrong in the same direction. The first put the brush on a
        // wrap-content Column, so it ran transparent at the top and dark at the bottom: the first
        // line of the LONGEST title was the least covered part of the screen, which is exactly the
        // case a scrim is for. Adding a fixed lead above the text improved every length but kept the
        // flaw in miniature — the lead is a constant while the text grows, so past about eight lines
        // the worst-covered line creeps back down. A flat floor plus a fixed ramp is
        // length-independent: line one and line ten sit on the same darkness.
        Column(
            modifier = Modifier
                .align(Alignment.BottomStart)
                .fillMaxWidth(),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(SCRIM_RAMP)
                    .background(
                        Brush.verticalGradient(
                            listOf(Color.Transparent, Color.Black.copy(alpha = SCRIM_ALPHA)),
                        ),
                    ),
            )
            Text(
                text = LocalItemShield.current.titleOf(short),
                style = MaterialTheme.typography.titleMedium,
                color = Color.White,
                modifier = Modifier
                    .fillMaxWidth()
                    .background(Color.Black.copy(alpha = SCRIM_ALPHA))
                    .padding(16.dp),
            )
        }
    }
}

/** Enough to keep white text legible over a bright frame, and light enough to read through. */
private const val SCRIM_ALPHA = 0.55f

/** The fade from picture to scrim, above the text. Fixed, so it reads the same at any title length. */
private val SCRIM_RAMP = 40.dp

@Composable
private fun ShortsEmpty(onBack: () -> Unit, modifier: Modifier = Modifier) {
    BackHandler(onBack = onBack)
    Surface(color = Color.Black, modifier = modifier.fillMaxSize()) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Text(
                text = stringResource(R.string.shorts_empty),
                style = MaterialTheme.typography.bodyLarge,
                color = Color.White,
            )
        }
        IconButton(
            onClick = onBack,
            modifier = Modifier
                .statusBarsPadding()
                .padding(8.dp),
        ) {
            Icon(Icons.Filled.Close, contentDescription = stringResource(R.string.close), tint = Color.White)
        }
    }
}

private data class ReelPlayback(
    val itemId: MediaItemId,
    val hasVideo: Boolean,
    val isBuffering: Boolean,
    val isPlaying: Boolean,
) {
    constructor(state: PlaybackState) : this(state.itemId, state.hasVideo, state.isBuffering, state.isPlaying)
}
