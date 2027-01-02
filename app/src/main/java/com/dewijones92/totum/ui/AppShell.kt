@file:Suppress("TooManyFunctions")

package com.dewijones92.totum.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Scaffold
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.tooling.preview.Preview
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.dewijones92.totum.AnswerSharedPages
import com.dewijones92.totum.R
import com.dewijones92.totum.SharedPages
import com.dewijones92.totum.cast.DeviceSends
import com.dewijones92.totum.cast.words
import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.data.subscription.PublishedItem
import com.dewijones92.totum.di.AppContainer
import com.dewijones92.totum.di.fake.FakeAppContainer
import com.dewijones92.totum.domain.MediaKind
import com.dewijones92.totum.domain.MediaSource
import com.dewijones92.totum.domain.PlayableItem
import com.dewijones92.totum.domain.ReelStart
import com.dewijones92.totum.navigation.TabNews
import com.dewijones92.totum.navigation.TabSeenStore
import com.dewijones92.totum.navigation.TopLevelDestination
import com.dewijones92.totum.parts.PartRequests
import com.dewijones92.totum.playback.PlaybackController
import com.dewijones92.totum.playback.PlaybackState
import com.dewijones92.totum.playback.showsPause
import com.dewijones92.totum.tell.Message
import com.dewijones92.totum.tell.MessageButton
import com.dewijones92.totum.tell.MessagePlace
import com.dewijones92.totum.tell.Teller
import com.dewijones92.totum.theme.TotumTheme
import com.dewijones92.totum.ui.ask.AnswerAskRequests
import com.dewijones92.totum.ui.common.BannerVisibility
import com.dewijones92.totum.ui.common.CountRecompositions
import com.dewijones92.totum.ui.common.Dock
import com.dewijones92.totum.ui.common.HeaderScrollHost
import com.dewijones92.totum.ui.common.ItemActionSheet
import com.dewijones92.totum.ui.common.LONG_OFFER_MS
import com.dewijones92.totum.ui.common.LocalAnimationsHidden
import com.dewijones92.totum.ui.common.LocalItemActions
import com.dewijones92.totum.ui.common.LocalQueueSkip
import com.dewijones92.totum.ui.common.MessageBar
import com.dewijones92.totum.ui.common.ProvidePlayStates
import com.dewijones92.totum.ui.common.RequestNotificationPermissionOnce
import com.dewijones92.totum.ui.common.ShellBannerEndsInPictureInPicture
import com.dewijones92.totum.ui.common.ShellBanners
import com.dewijones92.totum.ui.common.SteadyPlayback
import com.dewijones92.totum.ui.common.rememberBannerVisibility
import com.dewijones92.totum.ui.common.rememberFacedFrom
import com.dewijones92.totum.ui.common.rememberMessagePlace
import com.dewijones92.totum.ui.common.rememberSnackbarOffers
import com.dewijones92.totum.ui.library.LibraryScreen
import com.dewijones92.totum.ui.motion.sharedXAxis
import com.dewijones92.totum.ui.music.MusicScreen
import com.dewijones92.totum.ui.player.CommentReplies
import com.dewijones92.totum.ui.player.FullPlayerOverlay
import com.dewijones92.totum.ui.player.LocalPlayerLinks
import com.dewijones92.totum.ui.player.LocalPlayingItem
import com.dewijones92.totum.ui.player.OpenVideoOnLandscape
import com.dewijones92.totum.ui.player.PhonePlayerActions
import com.dewijones92.totum.ui.player.PhoneSleep
import com.dewijones92.totum.ui.player.VideoBounds
import com.dewijones92.totum.ui.player.WatchViewModel
import com.dewijones92.totum.ui.player.playerLinksFor
import com.dewijones92.totum.ui.player.rememberGestureLockControls
import com.dewijones92.totum.ui.player.rememberWatchActions
import com.dewijones92.totum.ui.playlist.AnswerLibraryRequests
import com.dewijones92.totum.ui.podcasts.PodcastsScreen
import com.dewijones92.totum.ui.queue.DockShown
import com.dewijones92.totum.ui.queue.GroupDownloadAsk
import com.dewijones92.totum.ui.queue.GroupMenuInThePlayer
import com.dewijones92.totum.ui.queue.QueueScreen
import com.dewijones92.totum.ui.queue.refinesTheOrder
import com.dewijones92.totum.ui.queue.rememberDockShown
import com.dewijones92.totum.ui.queue.rememberPhoneSurface
import com.dewijones92.totum.ui.settings.DriveBackupPrompt
import com.dewijones92.totum.ui.shorts.ShortsReelScreen
import com.dewijones92.totum.ui.videos.VideosScreen
import com.dewijones92.totum.video.VideoPlaybackLauncher
import kotlinx.coroutines.flow.filterNotNull
import java.time.Instant

/**
 * Top-level scaffold: bottom navigation across the app's pillars with
 * animated transitions between them.
 */
@Composable
fun AppShell(
    container: AppContainer,
    modifier: Modifier = Modifier,
    /**
     * Asking for the notification permission, injectable ONLY so a test can see that it happens
     * here and not behind playback.
     *
     * The defect was never inside the composable; it was this call site, which used to read
     * `playbackActive = playbackState != null`. A test that drove the composable directly passed
     * against the broken version, so it guarded nothing — putting the gate back would have been
     * green (found by an adversarial review, 2026-09-20).
     */
    askForNotifications: @Composable () -> Unit = { RequestNotificationPermissionOnce() },
    openPlayerRequest: Int = 0,
) {
    var selected by rememberSaveable { mutableStateOf(TopLevelDestination.Videos) }
    var showFullPlayer by rememberSaveable { mutableStateOf(false) }
    // Not the same as asked for: with nothing playing there is no player to see, and the page below is in front.
    var playerShown by remember { mutableStateOf(false) }
    var shortsReel by remember { mutableStateOf<ReelStart?>(null) }
    // "Go to channel" / "Go to podcast" work from ANY row because the shell hosts the destination once.
    val pages = remember { ShellPages() }
    val tabs = rememberTabNavigation()
    val banners = rememberBannerVisibility()
    val offers = rememberSnackbarOffers(container.teller)
    val controller = container.playbackController
    val shell by rememberShellPlayback(controller)
    CountRecompositions("shell")
    val watchViewModel: WatchViewModel = viewModel(factory = WatchViewModel.factory(container))

    ShellPrompts(container, askForNotifications)
    // The stage reports where the picture is, so the system animates from it rather
    // than cross-fading the whole app into the floating window.
    val videoBounds = remember { VideoBounds() }
    val inPip = floatingWindowState(shell, controller, videoBounds)
    WatchBindings(shell, watchViewModel)

    // A floating window is centimetres across: the nav bar, mini player and scrolling
    // description would leave no room for the picture, so it renders alone.
    if (inPip) {
        PictureInPicture(container, banners, shell?.hasVideo == true, modifier)
        return
    }

    val messages = rememberPlaceOfTheShell(container)
    val openPlayer = remember { { showFullPlayer = !container.kidLock.locked.value } }
    val reelsPlace = remember { ReelsPlace() }
    LandscapeOpensTheVideo(shell, reelOpen = shortsReel != null, reelsPlace, tabs, pages, openPlayer)
    AnswerOpenPlayerRequests(openPlayerRequest, controller, openPlayer)
    AnswerCastStarts(container.nearbyDevices.sends, container.teller)
    val uncover: (String) -> Unit = remember {
        {
                why ->
            Diag.log("nav", "$why: closing player=$showFullPlayer shorts=${shortsReel != null} tab=${selected.name}")
            showFullPlayer = false
            reelsPlace.askedFor(reelWasOpen = shortsReel != null)
            shortsReel = null
            container.orderPicks.closeRefine(why)
        }
    }
    AnswerShellRequests(container.sharedPages, tabs, pages, uncover) { selected = TopLevelDestination.Library }

    ProvideShellLocals(container, videoBounds, openPlayer, tabs, selected, offers, { showFullPlayer = false }) {
        val openSource: (MediaSource) -> Unit = remember {
            {
                    source ->
                pages.openSource(source)
                uncover("shell page opened")
            }
        }
        ProvidePlayStates(container, onOpenSource = openSource) {
            Box(modifier = modifier.fillMaxSize()) {
                val refining = refinesTheOrder(container)
                val pageCovered = playerShown || shortsReel != null
                val shellCovered = pageCovered || pages.open || refining
                ShellScaffold(
                    container,
                    banners,
                    selected,
                    tabs,
                    shellCovered,
                    openPlayer,
                    messages.takeUnless { shellCovered },
                    { selected = it }
                ) { shortsReel = it }

                // Same as the Videos tab's overlays: back should close the channel, not quit.
                CompositionLocalProvider(LocalAnimationsHidden provides pageCovered) { ShellOverlays(container, pages) }
                // Full player overlays the whole app (above the mini player + nav) when
                // expanded; the mini player keeps the audio/video running underneath.
                if (showFullPlayer) {
                    PlayerHost(shell != null, controller, container, watchViewModel, { playerShown = it }) {
                        showFullPlayer = false
                    }
                }

                // The Shorts reel is a full-screen overlay (above the nav + mini player),
                // so vertical swipes page between shorts without the app chrome in the way.
                shortsReel?.let { ShortsReelScreen(container, it, onBack = { shortsReel = null }) }
                if (shellCovered) {
                    val bottom = Modifier.align(Alignment.BottomCenter).navigationBarsPadding()
                    MessageBar(container.teller, messages, bottom)
                }
                // Last in the Box so it draws over everything, including the full player and
                // any overlay: "is the app doing something" is a question worth answering
                // from whatever screen the user is on.
                TopLayers(container, still = showFullPlayer || shortsReel != null) { showFullPlayer = false }
            }
        }
    }
}

/**
 * The callback, not the gate, looks at the pages: gating on them would open the player when a page closes, because the
 * gate flipping back on reads as a fresh request. What took the place of the reel was asked for, a page or a tab.
 */
@Composable
internal fun LandscapeOpensTheVideo(
    shell: ShellPlayback?,
    reelOpen: Boolean,
    reelsPlace: ReelsPlace,
    tabs: TabNavigation,
    pages: ShellPages,
    openPlayer: () -> Unit,
) {
    LaunchedEffect(reelOpen) { if (reelOpen) reelsPlace.reelOpened() }
    OpenVideoOnLandscape(shell?.hasVideo == true, shell?.itemId?.value, enabled = !reelOpen) { turned ->
        val wasTaken = reelsPlace.wasTaken()
        val pageInFront = if (turned) tabs.showSearch else wasTaken || tabs.anyPageOpen || pages.open
        if (!pageInFront) openPlayer()
    }
}

/**
 * Whether something that was asked for took the place of the reel. Asked for each time and answered once, because
 * Downloads and a playlist are shown by the Library tab itself, so no page says that they are open.
 */
internal class ReelsPlace {
    private var taken = false

    fun askedFor(reelWasOpen: Boolean) {
        if (reelWasOpen) taken = true
    }

    fun reelOpened() {
        taken = false
    }

    fun wasTaken(): Boolean = taken.also { taken = false }
}

@Composable
internal fun AnswerShellRequests(
    sharedPages: SharedPages,
    tabs: TabNavigation,
    pages: ShellPages,
    uncover: (String) -> Unit,
    onLibrary: () -> Unit,
) {
    AnswerLibraryRequests { what ->
        uncover("$what asked for, switching to the Library")
        tabs.tabChosen()
        onLibrary()
        pages.clear()
    }
    AnswerSharedPages(sharedPages) { page ->
        uncover("shared page asked for")
        pages.show(page, tabs)
    }
    AnswerAskRequests { from ->
        uncover("Ask asked for")
        pages.clear()
        tabs.openAsk(from)
    }
    ClearShellForExternalSearch(tabs) {
        uncover("external search asked for")
        pages.clear()
    }
}

/** Under the kid lock the locked stage lies over the shell and its bar, so what is told then is a toast. */
@Composable
private fun rememberPlaceOfTheShell(container: AppContainer): MessagePlace {
    val locked by container.kidLock.locked.collectAsStateWithLifecycle()
    return rememberMessagePlace(container.teller, open = !locked)
}

@Composable
private fun PictureInPicture(
    container: AppContainer,
    banners: BannerVisibility,
    hasVideo: Boolean,
    modifier: Modifier,
) {
    ShellBannerEndsInPictureInPicture(container, banners)
    FloatingVideo(hasVideo, container.playbackController.player, modifier)
}

@Suppress("LongParameterList")
/** Says that a cast start failed, and offers to try it again. */
@Composable
private fun AnswerCastStarts(sends: DeviceSends, teller: Teller) {
    val castResources = LocalResources.current
    val lifecycle = LocalLifecycleOwner.current
    LaunchedEffect(lifecycle, sends, teller) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            sends.starts.toSay.filterNotNull().collect { problem ->
                if (!sends.starts.take(problem)) return@collect
                val again = MessageButton(castResources.getString(R.string.cast_start_retry), LONG_OFFER_MS) {
                    sends.tryAgain(problem)
                }
                teller.tell(Message.Failure(problem.words(castResources), "cast", again))
            }
        }
    }
}

/**
 * Runs [onExternalSearch] while an external search request is waiting to be
 * applied: the search opens in the tabs' overlay, which the shell's own
 * overlays (a channel page, the full player, the shorts reel) are drawn
 * above — left in place they would hide the search that was asked for, so
 * the shell clears them.
 *
 * Keyed on the shell's pending request rather than the transient request
 * flow: the flow is consumed back to null by the tabs' overlay, possibly
 * before a lifecycle-aware collector here ever sees it (an activity resume
 * is exactly that shape), while the pending request stays put until the
 * search screen has applied it — so this cannot miss one.
 */
@Composable
private fun ClearShellForExternalSearch(tabs: TabNavigation, onExternalSearch: () -> Unit) {
    val pending = tabs.pendingSearchRequest
    LaunchedEffect(pending) {
        if (pending != null) onExternalSearch()
    }
}

@Composable
private fun ShellScaffold(
    container: AppContainer,
    banners: BannerVisibility,
    selected: TopLevelDestination,
    tabs: TabNavigation,
    covered: Boolean,
    onExpand: () -> Unit,
    messages: MessagePlace?,
    onSelect: (TopLevelDestination) -> Unit,
    onOpenShorts: (ReelStart) -> Unit,
) {
    CompositionLocalProvider(LocalAnimationsHidden provides covered) {
        Scaffold(
            topBar = { ShellBanners(container, selected, banners) },
            snackbarHost = { messages?.let { MessageBar(container.teller, it) } },
            bottomBar = {
                BottomBar(
                    container,
                    selected,
                    container.playbackController::togglePlayPause,
                    onExpand = onExpand,
                    onSelect = tabs.choosing { tab: TopLevelDestination ->
                        PartRequests.movedOn("a tab was chosen")
                        onSelect(tab)
                    },
                    onSkipNext = LocalQueueSkip.current?.next ?: {},
                )
            },
        ) { innerPadding ->
            TopLevelContent(container, selected, tabs, onOpenShorts, Modifier.padding(innerPadding))
        }
    }
}

@Composable
private fun rememberNewEpisodes(container: AppContainer, selected: TopLevelDestination): Int {
    val context = LocalContext.current
    val store = remember { TabSeenStore(context.applicationContext) }
    val seen by store.seen.collectAsStateWithLifecycle()
    val loaded by remember(container) { TabNews.recent(container.podcastRepository) }
        .collectAsStateWithLifecycle<List<PublishedItem>?>(initialValue = null)
    val episodes = loaded
    val current by rememberUpdatedState(episodes)
    val podcastsSeen = seen[TopLevelDestination.Podcasts]
    LaunchedEffect(podcastsSeen == null, episodes == null) {
        val now = current ?: return@LaunchedEffect
        if (podcastsSeen == null) {
            store.markSeen(
                TopLevelDestination.Podcasts,
                TabNews.recentIds(now, Instant.now()),
                "first run, so nothing is new yet"
            )
        }
    }
    DisposableEffect(selected) {
        fun look(why: String) {
            val now = current ?: return
            if (selected == TopLevelDestination.Podcasts) {
                store.markSeen(
                    selected,
                    TabNews.recentIds(now, Instant.now()),
                    why
                )
            }
        }
        look("tab opened")
        onDispose { look("tab left") }
    }
    val count = remember(episodes, podcastsSeen, selected) {
        TabNews.newEpisodes(episodes.orEmpty(), podcastsSeen, Instant.now())
    }
    LaunchedEffect(
        count
    ) { if (count > 0) Diag.log("nav", "Podcasts badge: $count episode(s) arrived since last looked") }
    return count
}

/** The mini player sitting above the tabs — one bar, so neither appears without the other. */
@Composable
private fun BottomBar(
    container: AppContainer,
    selected: TopLevelDestination,
    onTogglePlayPause: () -> Unit,
    onExpand: () -> Unit,
    onSelect: (TopLevelDestination) -> Unit,
    onSkipNext: () -> Unit,
) {
    val starting by container.playbackQueue.starting.collectAsStateWithLifecycle()
    val news by container.groupNews.states.collectAsStateWithLifecycle()
    val groups by remember(container) { container.sourceGroupStore.observeGroups() }
        .collectAsStateWithLifecycle(initialValue = emptyList())
    val fresh = groups.sumOf { news[it.id.value]?.fresh?.size ?: 0 }
    val newEpisodes = rememberNewEpisodes(container, selected)
    val badges = TabNews.badges(
        mapOf(TopLevelDestination.Library to fresh, TopLevelDestination.Podcasts to newEpisodes),
        selected,
    )
    val dock = rememberDockShown(container.targets)
    val remote = (dock as? DockShown.Remote)?.remote
    val target = remote?.let { rememberTargetPlayer(container, it) }
    val row by container.playbackQueue.nowPlaying.collectAsStateWithLifecycle()
    SteadyPlayback(
        container.playbackController
    ) { session ->
        if (target != null) {
            ProvideTargetPlayer(target) {
                DockFor(
                    target.state,
                    null,
                    selected,
                    { target.actions.setPlaying(!target.state.showsPause()) },
                    onExpand,
                    onSelect,
                    target.actions::skipNext,
                    badges,
                )
            }
        } else {
            val state = rememberFacedFrom(session, row?.item, "mini player")
            val onMiniPlayPause: () -> Unit = {
                state?.let { container.playbackController.setPlaying(!it.showsPause()) } ?: onTogglePlayPause()
            }
            DockFor(state, starting, selected, onMiniPlayPause, onExpand, onSelect, onSkipNext, badges)
        }
    }
}

@Suppress("LongParameterList")
@Composable
private fun DockFor(
    state: PlaybackState?,
    starting: com.dewijones92.totum.queue.Starting?,
    selected: TopLevelDestination,
    onTogglePlayPause: () -> Unit,
    onExpand: () -> Unit,
    onSelect: (TopLevelDestination) -> Unit,
    onSkipNext: () -> Unit,
    badges: Map<TopLevelDestination, Int>,
) {
    Dock(
        state = state,
        starting = starting,
        selected = selected,
        // Logged because a real report could not answer "did this happen when I switched
        // tabs?" — nothing recorded that the user had, so the question was unanswerable.
        onSelect = { destination ->
            Diag.log("nav", "tab $selected -> $destination")
            onSelect(destination)
        },
        onTogglePlayPause = onTogglePlayPause,
        onExpand = onExpand,
        onSkipNext = onSkipNext,
        badges = badges,
    )
}

@Composable
private fun PlayerHost(
    phonePlaying: Boolean,
    controller: PlaybackController,
    container: AppContainer,
    watchViewModel: WatchViewModel,
    onShown: (Boolean) -> Unit,
    onDismiss: () -> Unit,
) {
    val dock = rememberDockShown(container.targets)
    val remote = (dock as? DockShown.Remote)?.remote
    val shown = remote != null || phonePlaying
    DisposableEffect(shown) {
        onShown(shown)
        onDispose { onShown(false) }
    }
    when {
        remote != null -> TargetPlayerHost(container, remote, onDismiss)
        phonePlaying -> FullPlayerHost(controller, container, watchViewModel, onDismiss)
    }
}

/** Hosts the full-player overlay, wiring it to the one playback controller. */
@Composable
private fun FullPlayerHost(
    controller: PlaybackController,
    container: AppContainer,
    watchViewModel: WatchViewModel,
    onDismiss: () -> Unit,
) {
    val row by container.playbackQueue.nowPlaying.collectAsStateWithLifecycle()
    SteadyPlayback(controller) { session ->
        rememberFacedFrom(session, row?.item, "full player")
            ?.let { FullPlayerFor(it, controller, container, watchViewModel, onDismiss) }
    }
}

@Composable
private fun FullPlayerFor(
    state: PlaybackState,
    controller: PlaybackController,
    container: AppContainer,
    watchViewModel: WatchViewModel,
    onDismiss: () -> Unit,
) {
    CountRecompositions("player")
    val comments by watchViewModel.comments.collectAsStateWithLifecycle()
    val replies by watchViewModel.replies.collectAsStateWithLifecycle()
    val related by watchViewModel.related.collectAsStateWithLifecycle()
    val sleepTimer = container.sleepTimer.state.collectAsStateWithLifecycle()
    val quality by watchViewModel.quality.collectAsStateWithLifecycle()
    val queueState by container.playbackQueue.state.collectAsStateWithLifecycle()
    val upNext = queueState.upNext
    var showItemSheet by remember { mutableStateOf(false) }
    // What is PLAYING, not where the cursor is. Those differ for a peek and for anything
    // played before the queue hydrated, and this used to read the cursor — so the player's
    // item actions (add to queue, play next, add to playlist) silently vanished for exactly
    // those items, leaving quality and speed as the only things you could reach. Falls back
    // to the cursor for a session where the queue itself did not start playback.
    val nowPlaying by container.playbackQueue.nowPlaying.collectAsStateWithLifecycle()
    val playing = nowPlaying ?: queueState.current?.item
    val currentIndex = queueState.currentIndex
    val settings by container.appPreferences.settings.collectAsStateWithLifecycle()
    val lock = rememberGestureLockControls(container.gestureLock)
    val actions = remember(controller, container) {
        PhonePlayerActions(
            controller = controller,
            skip = { direction -> container.queueSkips.skip(direction, "the player") },
            repeat = container.appPreferences::setRepeatMode,
            sleep = PhoneSleep(
                container.sleepTimer::start,
                container.sleepTimer::stopAfterCurrentItem,
                container.sleepTimer::cancel,
            ),
        )
    }

    CompositionLocalProvider(
        LocalPlayingItem provides playing?.item,
        LocalPlayerLinks provides playerLinksFor(
            playing?.item,
            container.musicCatalogue,
            queueState.entries,
            currentIndex,
            container.sleepTimer,
            state.chapters,
            container.songWords,
            container.karaoke,
        )
    ) {
        FullPlayerOverlay(
            state = state,
            player = controller.player,
            comments = comments,
            replies = CommentReplies(
                threads = replies,
                onToggle = watchViewModel::toggleReplies,
                onLoadMore = watchViewModel::loadMoreReplies,
                onWanted = watchViewModel::loadComments,
                onRetry = watchViewModel::retryComments,
                onSelectSort = watchViewModel::selectCommentSort,
                onLoadMoreComments = watchViewModel::loadMoreComments,
                onRetryReplies = watchViewModel::retryReplies,
            ),
            related = related,
            watchActions = rememberWatchActions(watchViewModel),
            quality = qualityControl(quality, watchViewModel, pictureOfTheAudioCopy(playing, quality, state)),
            sleepTimer = sleepTimer,
            onDismiss = onDismiss,
            onPlayRelated = watchViewModel::playRelated,
            actions = actions,
            toggles = playbackToggles(state, actions, container, settings)
                .copy(singer = singerSwitch(container, playing), volumes = volumesControl(container, playing)),
            lock = lock,
            queue = upNextControls(container.playbackQueue, upNext).copy(
                groupMenu = { group, open, onClose ->
                    GroupMenuInThePlayer(container, rememberPhoneSurface(container), group, open, onClose)
                },
            ),
            onMore = { showItemSheet = true }.takeIf { playing != null },
        )
    }

    PlayingItemSheet(playing, showItemSheet) { showItemSheet = false }
}

/**
 * The SAME sheet the rows use, for whatever is playing — so the player can never offer less
 * than a long-press does. Wired to the current QUEUE entry, which carries the real item and
 * its handle rather than a PlaybackState reconstruction.
 *
 * Every action comes from the app-wide [ItemActions]. It used to re-implement download,
 * mark-played and go-to-channel here, which is the very duplication that made menus differ
 * between screens in the first place.
 */
@Composable
internal fun PlayingItemSheet(
    playing: PlayableItem?,
    visible: Boolean,
    onDismiss: () -> Unit,
) {
    val item = playing?.item ?: return
    if (!visible) return
    ItemActionSheet(item, onDismiss, pillar = playing.pillar)
}

@Composable
private fun pictureOfTheAudioCopy(
    playing: PlayableItem?,
    quality: VideoPlaybackLauncher.QualityState,
    state: PlaybackState,
): (() -> Unit)? {
    val actions = LocalItemActions.current ?: return null
    val item = playing?.takeIf {
        it.pillar == MediaKind.VIDEO && !quality.canListen && !state.hasVideo && !state.onCastDevice
    }?.item
    return item?.let { { actions.watch(it) } }
}

@Preview(showBackground = true)
@Composable
private fun AppShellPreview() {
    TotumTheme { AppShell(FakeAppContainer()) }
}

/**
 * The selected pillar's screen, cross-faded as the bottom navigation changes.
 *
 * Each destination keeps its own state while you are away from it. Switching tabs
 * tears the outgoing screen out of composition, so without this a glance at the queue
 * threw away a long scroll through subscriptions and dropped you back at the top —
 * which made the tabs feel unsafe to use. [rememberSaveableStateHolder] is what a
 * NavHost uses for the same job: state saved under a key per destination, restored when
 * that destination comes back.
 *
 * Applied around the whole `when` rather than per screen on purpose. A tab that has to
 * opt in is a bug waiting for the next tab to be added.
 */
@Composable
private fun TopLevelContent(
    container: AppContainer,
    selected: TopLevelDestination,
    tabs: TabNavigation,
    onOpenShorts: (ReelStart) -> Unit,
    modifier: Modifier,
) {
    Box(modifier) {
        TopLevelTabs(container, selected, onOpenShorts)
        TabOverlays(container, tabs)
    }
}

@Composable
private fun TopLevelTabs(
    container: AppContainer,
    selected: TopLevelDestination,
    onOpenShorts: (ReelStart) -> Unit,
) {
    val stateHolder = rememberSaveableStateHolder()
    AnimatedContent(
        targetState = selected,
        label = "top-level-destination",
        // Shared-axis rather than the default cross-fade-and-scale. Tabs sit in a row, so
        // moving right should look like moving right — a fade alone tells you something
        // changed but not which way you went, and the scale reads as a dialog opening.
        transitionSpec = { sharedXAxis(forward = targetState.ordinal > initialState.ordinal) },
    ) { destination ->
        stateHolder.SaveableStateProvider(destination.name) {
            Destination(container, destination, onOpenShorts)
        }
    }
}

/** The one place a destination maps to its screen. */
@Composable
private fun Destination(
    container: AppContainer,
    destination: TopLevelDestination,
    onOpenShorts: (ReelStart) -> Unit,
) {
    HeaderScrollHost("tab ${destination.name}") {
        when (destination) {
            TopLevelDestination.Videos -> VideosScreen(container, onOpenShorts = onOpenShorts)
            TopLevelDestination.Podcasts -> PodcastsScreen(container)
            TopLevelDestination.Queue -> QueueScreen(container)
            TopLevelDestination.Music -> MusicScreen(container)
            TopLevelDestination.Library -> LibraryScreen(container)
        }
    }
}

@Composable
private fun ShellPrompts(container: AppContainer, askForNotifications: @Composable () -> Unit) {
    // Unconditional, and above everything: a dialog that waits for a playback state is a dialog
    // that opens over a playing video and pauses it.
    askForNotifications()
    GroupDownloadAsk(container)
    DriveBackupPrompt(container)
}
