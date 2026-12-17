package com.dewijones92.totum.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.data.queue.QueueEntry
import com.dewijones92.totum.data.targets.PlayerFeature
import com.dewijones92.totum.data.targets.SwitchOffBox
import com.dewijones92.totum.data.targets.TargetAction
import com.dewijones92.totum.data.targets.TargetControl
import com.dewijones92.totum.data.targets.TargetEntry
import com.dewijones92.totum.data.targets.TargetState
import com.dewijones92.totum.data.targets.Unavailable
import com.dewijones92.totum.data.targets.kindEmoji
import com.dewijones92.totum.data.targets.onATarget
import com.dewijones92.totum.data.targets.switchOffBox
import com.dewijones92.totum.data.targets.toQueueEntry
import com.dewijones92.totum.data.targets.toSnapshot
import com.dewijones92.totum.data.targets.unavailableFeatures
import com.dewijones92.totum.di.AppContainer
import com.dewijones92.totum.domain.MediaItem
import com.dewijones92.totum.domain.PlayableItem
import com.dewijones92.totum.domain.RepeatMode
import com.dewijones92.totum.playback.ActiveMode
import com.dewijones92.totum.playback.ModeInputs
import com.dewijones92.totum.playback.PlaybackState
import com.dewijones92.totum.playback.SleepTimerState
import com.dewijones92.totum.playback.activeModesOf
import com.dewijones92.totum.settings.AppPreferences
import com.dewijones92.totum.targets.SwitchOffChoice
import com.dewijones92.totum.targets.TargetDeck
import com.dewijones92.totum.targets.asTimerState
import com.dewijones92.totum.targets.stillToCome
import com.dewijones92.totum.targets.toPlaybackState
import com.dewijones92.totum.ui.common.CountRecompositions
import com.dewijones92.totum.ui.common.LivePosition
import com.dewijones92.totum.ui.common.LocalActiveModes
import com.dewijones92.totum.ui.common.LocalListeningSwitch
import com.dewijones92.totum.ui.common.LocalLivePosition
import com.dewijones92.totum.ui.common.LocalMoments
import com.dewijones92.totum.ui.common.LocalPictureOffer
import com.dewijones92.totum.ui.common.LocalQueueSkip
import com.dewijones92.totum.ui.common.LocalSnackbarOffers
import com.dewijones92.totum.ui.common.QueueSkip
import com.dewijones92.totum.ui.common.face
import com.dewijones92.totum.ui.common.steady
import com.dewijones92.totum.ui.player.CommentReplies
import com.dewijones92.totum.ui.player.FullPlayerOverlay
import com.dewijones92.totum.ui.player.LocalDestinationStrip
import com.dewijones92.totum.ui.player.LocalPlayerDestination
import com.dewijones92.totum.ui.player.LocalPlayerLinks
import com.dewijones92.totum.ui.player.LocalPlayingItem
import com.dewijones92.totum.ui.player.LocalTrail
import com.dewijones92.totum.ui.player.LocalUnavailable
import com.dewijones92.totum.ui.player.PlayerActions
import com.dewijones92.totum.ui.player.PlayerDestination
import com.dewijones92.totum.ui.player.PlayerDestinationTheme
import com.dewijones92.totum.ui.player.PlayerLinks
import com.dewijones92.totum.ui.player.QualityControl
import com.dewijones92.totum.ui.player.QueueControls
import com.dewijones92.totum.ui.player.TargetPlayerActions
import com.dewijones92.totum.ui.player.WatchActions
import com.dewijones92.totum.ui.player.WatchViewModel.CommentsState
import com.dewijones92.totum.ui.player.WatchViewModel.RelatedState
import com.dewijones92.totum.ui.player.endOfGroupSleep
import com.dewijones92.totum.ui.queue.SelectedRemote
import com.dewijones92.totum.ui.queue.TargetStrip
import com.dewijones92.totum.ui.queue.rememberPlayingAfterThisOnTarget
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

@Suppress("LongParameterList")
internal class TargetPlayer(
    val state: PlaybackState,
    val playable: PlayableItem,
    val actions: PlayerActions,
    val destination: PlayerDestination,
    val unavailable: Map<PlayerFeature, Unavailable>,
    val live: State<LivePosition>,
    val sleepTimer: State<SleepTimerState>,
    val queue: QueueControls,
    val repeat: RepeatMode,
    val modes: StateFlow<List<ActiveMode>>,
    val links: PlayerLinks,
    val strip: @Composable (Modifier, @Composable () -> Unit) -> Unit,
)

internal val TARGET_REPEAT_OPTIONS: List<RepeatMode> = RepeatMode.entries.filter { it.onATarget }

@Composable
internal fun rememberTargetPlayer(container: AppContainer, remote: SelectedRemote): TargetPlayer? {
    val targets = container.targets
    val live = remote.state
    val id = live.target.id
    val latest = rememberUpdatedState(live)
    val colour = rememberUpdatedState(remote.colour)
    val box = rememberSwitchOffBox(container.appPreferences, live)
    val switchesOff = box.value.checked && live.canSwitchOff
    val playable = live.current?.toQueueEntry()?.item
    val face = playable?.item?.face()
    val mapped = face?.let { live.toPlaybackState(it) }
    val steady = remember(mapped) { mapped?.steady() }
    val position = rememberUpdatedState(LivePosition(live.positionMs.coerceAtLeast(0), 0))
    val sleepTimer = rememberUpdatedState(live.sleep.asTimerState())
    val actions = remember(id, targets, switchesOff) { TargetPlayerActions(id, { latest.value }, targets, switchesOff) }
    val destination = remember(id, live.target.label, live.target.kind, remote.colour) {
        PlayerDestination(id, live.target.label, live.target.kindEmoji, live.target.kind, remote.colour)
    }
    val unavailableNow = live.unavailableFeatures()
    val unavailable = remember(unavailableNow) { unavailableNow }
    val playingAfterThis = rememberPlayingAfterThisOnTarget(targets, LocalSnackbarOffers.current)
    val queue = remember(id, live.entries, live.at, playingAfterThis) {
        targetQueueControls(live, targets, playingAfterThis)
    }
    val links = remember(id, live.entries, live.at, switchesOff) {
        val snapshot = live.entries.toSnapshot(live.at)
        PlayerLinks(
            endOfGroup = endOfGroupSleep(snapshot.entries, snapshot.currentIndex) { ids, title ->
                targets.sleepAfterItems(id, ids.map { it.value }, title, switchesOff)
            },
        )
    }
    val modes = remember(id) { MutableStateFlow<List<ActiveMode>>(emptyList()) }
    val modeList = activeModesOf(ModeInputs(repeat = live.repeat, sleepTimer = sleepTimer.value != SleepTimerState.Off))
    SideEffect { modes.value = modeList }
    val strip = remember(targets, id) {
        val choice = SwitchOffChoice(targets, container.appPreferences::setSwitchOffWhenTimerEnds)
        val render: @Composable (Modifier, @Composable () -> Unit) -> Unit = { modifier, menu ->
            val now = latest.value
            TargetStrip(
                targets = targets,
                state = now,
                colour = colour.value,
                switchOff = box.value,
                onSwitchOff = { choice.tick(latest.value, box.value, it) },
                modifier = modifier,
                actions = menu,
            )
        }
        render
    }
    LaunchedEffect(id, mapped == null) {
        Diag.log(
            "targets",
            "dewidebug $id: the one player " +
                if (mapped == null) {
                    "has nothing to show for this target (current=${live.current?.item?.itemId}); the phone's stays"
                } else {
                    "plays on ${live.target.label} [kind=${live.target.kind} unavailable=${unavailable.keys}]"
                },
        )
    }
    if (steady == null || playable == null) return null
    return remember(steady, playable, actions, destination, unavailable, queue, links, strip) {
        TargetPlayer(
            state = steady,
            playable = playable,
            actions = actions,
            destination = destination,
            unavailable = unavailable,
            live = position,
            sleepTimer = sleepTimer,
            queue = queue,
            repeat = live.repeat,
            modes = modes,
            links = links,
            strip = strip,
        )
    }
}

@Composable
private fun rememberSwitchOffBox(preferences: AppPreferences, live: TargetState): State<SwitchOffBox> {
    val id = live.target.id
    val savedFlow = remember(preferences, id) {
        preferences.settings.map { id in it.switchOffTargets }.distinctUntilChanged()
    }
    val saved by savedFlow.collectAsStateWithLifecycle(id in preferences.settings.value.switchOffTargets)
    return rememberUpdatedState(switchOffBox(live.sleep, saved))
}

@Composable
internal fun ProvideTargetPlayer(player: TargetPlayer, content: @Composable () -> Unit) {
    val skip = remember(player.actions) { QueueSkip(player.actions::skipPrevious, player.actions::skipNext) }
    CompositionLocalProvider(
        LocalPlayerDestination provides player.destination,
        LocalUnavailable provides player.unavailable,
        LocalDestinationStrip provides player.strip,
        LocalLivePosition provides player.live,
        LocalQueueSkip provides skip,
        LocalActiveModes provides player.modes,
        LocalListeningSwitch provides null,
        LocalPictureOffer provides null,
        LocalTrail provides null,
        LocalMoments provides null,
        LocalPlayerLinks provides player.links,
        LocalPlayingItem provides player.playable.item,
        content = content,
    )
}

internal fun targetQueueControls(
    state: TargetState,
    deck: TargetDeck,
    playingAfterThis: ((TargetState, MediaItem) -> Unit)? = null,
): QueueControls {
    val upNext: List<Pair<Int, TargetEntry>> = state.stillToCome().map { it.index to it.value }
    val entries: List<QueueEntry> = upNext.mapNotNull { it.second.toQueueEntry() }
    val id = state.target.id
    return QueueControls(
        upNext = entries,
        onPlay = { i ->
            upNext.getOrNull(i)?.let { (index, entry) ->
                deck.act(id, TargetControl(TargetAction.JUMP, index = index, itemId = entry.item.itemId))
            }
        },
        onRemove = { i ->
            upNext.getOrNull(i)?.let { (index, entry) ->
                deck.act(id, TargetControl(TargetAction.REMOVE, index = index, itemId = entry.item.itemId))
            }
        },
        onPlayingAfterThis = playingAfterThis?.let { place ->
            {
                    i ->
                entries.getOrNull(i)?.item?.item?.let { media -> place(state, media) }
            }
        },
    )
}

@Composable
internal fun TargetPlayerHost(container: AppContainer, remote: SelectedRemote, onDismiss: () -> Unit) {
    val player = rememberTargetPlayer(container, remote) ?: return
    val settings by container.appPreferences.settings.collectAsStateWithLifecycle()
    var showItemSheet by remember { mutableStateOf(false) }
    CountRecompositions("target player")
    ProvideTargetPlayer(player) {
        PlayerDestinationTheme(player.destination) {
            FullPlayerOverlay(
                state = player.state,
                player = null,
                comments = CommentsState.Loaded(emptyList()),
                replies = CommentReplies.None,
                related = RelatedState.Loaded(emptyList()),
                watchActions = WatchActions.ReadOnly,
                quality = QualityControl.None,
                sleepTimer = player.sleepTimer,
                onDismiss = onDismiss,
                onPlayRelated = { _: MediaItem -> },
                actions = player.actions,
                onMore = { showItemSheet = true },
                toggles = playbackToggles(
                    player.state,
                    player.actions,
                    container,
                    settings,
                    repeatMode = player.repeat,
                    repeatOptions = TARGET_REPEAT_OPTIONS,
                ),
                queue = player.queue,
            )
        }
    }
    PlayingItemSheet(player.playable, showItemSheet) { showItemSheet = false }
}
