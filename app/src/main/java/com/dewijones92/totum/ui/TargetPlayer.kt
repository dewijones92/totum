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
import com.dewijones92.totum.data.targets.PlayerFeature
import com.dewijones92.totum.data.targets.TargetState
import com.dewijones92.totum.data.targets.Unavailable
import com.dewijones92.totum.data.targets.offersListenOrWatch
import com.dewijones92.totum.data.targets.onATarget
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
import com.dewijones92.totum.targets.asTimerState
import com.dewijones92.totum.targets.toPlaybackState
import com.dewijones92.totum.ui.common.CountRecompositions
import com.dewijones92.totum.ui.common.LivePosition
import com.dewijones92.totum.ui.common.LocalActiveModes
import com.dewijones92.totum.ui.common.LocalListeningSwitch
import com.dewijones92.totum.ui.common.LocalLivePosition
import com.dewijones92.totum.ui.common.LocalMoments
import com.dewijones92.totum.ui.common.LocalOtherPlaces
import com.dewijones92.totum.ui.common.LocalPictureOffer
import com.dewijones92.totum.ui.common.LocalQueueSkip
import com.dewijones92.totum.ui.common.LocalQueueStays
import com.dewijones92.totum.ui.common.QueueSkip
import com.dewijones92.totum.ui.common.face
import com.dewijones92.totum.ui.common.steady
import com.dewijones92.totum.ui.family.StaysChosenWhileShown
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
import com.dewijones92.totum.ui.player.asDestination
import com.dewijones92.totum.ui.player.endOfGroupSleep
import com.dewijones92.totum.ui.queue.GroupMenuInThePlayer
import com.dewijones92.totum.ui.queue.SelectedRemote
import com.dewijones92.totum.ui.queue.playRow
import com.dewijones92.totum.ui.queue.rememberDeviceSurface
import com.dewijones92.totum.ui.queue.rememberQueueChanges
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

@Suppress("LongParameterList")
internal class TargetPlayer(
    val state: PlaybackState,
    val playable: PlayableItem,
    val actions: PlayerActions,
    val destination: PlayerDestination,
    val unavailable: Map<PlayerFeature, Unavailable>,
    val live: State<LivePosition>,
    val sleepTimer: State<SleepTimerState>,
    val quality: QualityControl,
    val queue: QueueControls,
    val repeat: RepeatMode,
    val modes: StateFlow<List<ActiveMode>>,
    val links: PlayerLinks,
    val strip: @Composable (Modifier, @Composable () -> Unit) -> Unit,
)

internal val TARGET_REPEAT_OPTIONS: List<RepeatMode> = RepeatMode.entries.filter { it.onATarget }

@Composable
private fun rememberTargetQuality(live: TargetState, actions: TargetPlayerActions): QualityControl {
    val canListen = live.offersListenOrWatch
    val listening = canListen && live.sound.audioOnly
    return remember(canListen, listening, actions) {
        QualityControl(
            options = emptyList(),
            selectedId = null,
            onSelect = {},
            canListen = canListen,
            listening = listening,
            onListen = { actions.setAudioOnly(true) },
            onWatch = { actions.setAudioOnly(false) },
        )
    }
}

@Composable
internal fun rememberTargetPlayer(container: AppContainer, remote: SelectedRemote): TargetPlayer? {
    val targets = container.targets
    val live = remote.state
    val id = live.target.id
    val latest = rememberUpdatedState(live)
    val colour = rememberUpdatedState(remote.colour)
    val switchOff = rememberSwitchOffBox(container.appPreferences, live)
    val switchesOff = switchOff.box.value.checked && live.canSwitchOff
    val playable = live.current?.toQueueEntry()?.item
    val face = playable?.item?.face()
    val mapped = face?.let { live.toPlaybackState(it) }
    val steady = remember(mapped) { mapped?.steady() }
    val position = rememberUpdatedState(LivePosition(live.positionMs.coerceAtLeast(0), 0))
    val sleepTimer = rememberUpdatedState(live.sleep.asTimerState())
    val actions = remember(id, targets, switchesOff) { TargetPlayerActions(id, { latest.value }, targets, switchesOff) }
    val destination = remember(id, live.target.label, live.target.kind, remote.colour) {
        live.target.asDestination(remote.colour)
    }
    val unavailableNow = live.unavailableFeatures()
    val unavailable = remember(unavailableNow) { unavailableNow }
    val edits = remember(targets, id) { targets.queues.on(id) }
    val changes = rememberQueueChanges(edits)
    val queue = remember(id, live.entries, live.at, changes) {
        queueControls(live.toSnapshot().upNext, changes) { targets.playRow(latest.value, it.item.item.id) }.copy(
            groupMenu = { group, open, onClose ->
                val surface = rememberDeviceSurface(targets, id, latest, colour.value)
                GroupMenuInThePlayer(container, surface, group, open, onClose)
            },
        )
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
    val strip = rememberTargetStrip(container, latest, colour, switchOff)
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
    val quality = rememberTargetQuality(live, actions)
    if (steady == null || playable == null) return null
    return remember(steady, playable, actions, destination, unavailable, quality, queue, links, strip) {
        TargetPlayer(
            state = steady,
            playable = playable,
            actions = actions,
            destination = destination,
            unavailable = unavailable,
            live = position,
            sleepTimer = sleepTimer,
            quality = quality,
            queue = queue,
            repeat = live.repeat,
            modes = modes,
            links = links,
            strip = strip,
        )
    }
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
        LocalQueueStays provides null,
        LocalListeningSwitch provides null,
        LocalPictureOffer provides null,
        LocalTrail provides null,
        LocalMoments provides null,
        LocalOtherPlaces provides null,
        LocalPlayerLinks provides player.links,
        LocalPlayingItem provides player.playable.item,
        content = content,
    )
}

@Composable
internal fun TargetPlayerHost(container: AppContainer, remote: SelectedRemote, onDismiss: () -> Unit) {
    StaysChosenWhileShown(container.targets, remote.state.target.id)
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
                quality = player.quality,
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
