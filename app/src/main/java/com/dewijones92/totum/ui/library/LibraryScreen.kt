package com.dewijones92.totum.ui.library

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.outlined.CollectionsBookmark
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.dewijones92.totum.R
import com.dewijones92.totum.clock.libraryClock
import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.dailyalarms.DailyAlarmNotifications
import com.dewijones92.totum.dailyalarms.DailyAlarmsActivity
import com.dewijones92.totum.dailyalarms.dayPhrase
import com.dewijones92.totum.data.download.Folded
import com.dewijones92.totum.data.home.HomeJobState
import com.dewijones92.totum.di.AppContainer
import com.dewijones92.totum.di.fake.FakeAppContainer
import com.dewijones92.totum.domain.CleanupGroup
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.PlayState
import com.dewijones92.totum.domain.PlaylistId
import com.dewijones92.totum.domain.StorageUsage
import com.dewijones92.totum.domain.carryOn
import com.dewijones92.totum.domain.formatBytes
import com.dewijones92.totum.domain.isPaused
import com.dewijones92.totum.domain.searchableText
import com.dewijones92.totum.downloads.AnswerDownloadsRequests
import com.dewijones92.totum.downloads.DownloadsSection
import com.dewijones92.totum.stars.STARRED_PLAYLIST
import com.dewijones92.totum.theme.TotumTheme
import com.dewijones92.totum.ui.account.AccountScreen
import com.dewijones92.totum.ui.common.BackHeader
import com.dewijones92.totum.ui.common.CountRecompositions
import com.dewijones92.totum.ui.common.DownloadDetailsButton
import com.dewijones92.totum.ui.common.DownloadDetailsIcon
import com.dewijones92.totum.ui.common.DownloadFactsLine
import com.dewijones92.totum.ui.common.ListPlace
import com.dewijones92.totum.ui.common.ListThenDetail
import com.dewijones92.totum.ui.common.LocalOpensDetails
import com.dewijones92.totum.ui.common.LocalPlayStates
import com.dewijones92.totum.ui.common.MediaItemRow
import com.dewijones92.totum.ui.common.PageBackHandler
import com.dewijones92.totum.ui.common.SelectableMediaList
import com.dewijones92.totum.ui.common.TrackPlace
import com.dewijones92.totum.ui.common.downloadFactsOf
import com.dewijones92.totum.ui.common.fileLineOf
import com.dewijones92.totum.ui.common.filter
import com.dewijones92.totum.ui.common.filterOutcome
import com.dewijones92.totum.ui.common.filteredByItems
import com.dewijones92.totum.ui.common.headersSlide
import com.dewijones92.totum.ui.common.isDownloadLocked
import com.dewijones92.totum.ui.common.rememberItemFilters
import com.dewijones92.totum.ui.common.rememberListFilter
import com.dewijones92.totum.ui.common.rowCard
import com.dewijones92.totum.ui.common.rowFacts
import com.dewijones92.totum.ui.common.scrollsAway
import com.dewijones92.totum.ui.common.told
import com.dewijones92.totum.ui.common.transferText
import com.dewijones92.totum.ui.group.GroupScreen
import com.dewijones92.totum.ui.history.PlayHistoryScreen
import com.dewijones92.totum.ui.inbox.NewFromPhonesScreen
import com.dewijones92.totum.ui.karaoke.KaraokeScreen
import com.dewijones92.totum.ui.kids.KidsCornerScreen
import com.dewijones92.totum.ui.kidtv.KidTvScreen
import com.dewijones92.totum.ui.longones.LongOnesScreen
import com.dewijones92.totum.ui.playlist.AnswerPlaylistRequests
import com.dewijones92.totum.ui.playlist.LocalPlaylistDetailScreen
import com.dewijones92.totum.ui.playlist.LocalPlaylistsScreen
import com.dewijones92.totum.ui.playlist.rememberPlaylistAdder
import com.dewijones92.totum.ui.stats.StatsScreen
import com.dewijones92.totum.ui.subscriptions.AllSubscriptionsScreen
import com.dewijones92.totum.ui.trip.TripScreen
import kotlinx.coroutines.launch
import java.time.LocalDate

private enum class LibraryPage {
    HOME, PLAYLISTS, HISTORY, SUBSCRIPTIONS, ACCOUNT, STATS, DOWNLOADS, JELLYFIN, KID_TV, TRIP, PHONE_MEDIA, LONG_ONES,
    NEW_FROM_PHONES, KIDS_CORNER, KARAOKE,
}

@Composable
fun LibraryScreen(container: AppContainer, modifier: Modifier = Modifier) {
    var pageName by rememberSaveable { mutableStateOf(LibraryPage.HOME.name) }
    val page = LibraryPage.valueOf(pageName)
    val go: (LibraryPage) -> Unit = { pageName = it.name }
    // The id is a value class over a String, so it saves as one and needs no saver.
    var openPlaylistId by rememberSaveable { mutableStateOf<String?>(null) }
    val playlist = openPlaylistId?.let(::PlaylistId)
    var openGroupId by rememberSaveable { mutableStateOf<String?>(null) }
    var downloadsSection by rememberSaveable { mutableStateOf<String?>(null) }
    AnswerDownloadsRequests(consume = true) { asked ->
        openGroupId = null
        openPlaylistId = null
        downloadsSection = asked.name
        pageName = LibraryPage.DOWNLOADS.name
    }
    AnswerPlaylistRequests(consume = true) { asked ->
        openGroupId = null
        pageName = LibraryPage.PLAYLISTS.name
        openPlaylistId = asked.value
    }
    TrackPlace("library") { "page=${page.name.lowercase()} playlist=$openPlaylistId group=$openGroupId" }

    PageBackHandler(enabled = openGroupId != null || playlist != null || page != LibraryPage.HOME) {
        val from = if (openGroupId != null) "group" else if (playlist != null) "playlist" else page.name.lowercase()
        Diag.log("nav", "back from library $from")
        if (openGroupId != null) {
            openGroupId = null
        } else if (playlist != null) {
            openPlaylistId = null
        } else {
            go(LibraryPage.HOME)
        }
    }
    val home = { go(LibraryPage.HOME) }
    ListThenDetail(openGroupId, listKey = "library groups", list = {
        ListThenDetail(playlist, listKey = "library ${page.name.lowercase()}", list = {
            ListThenDetail(page.takeIf { it != LibraryPage.HOME }, listKey = "library home", list = {
                LibraryHome(
                    container,
                    onOpenPlaylists = { go(LibraryPage.PLAYLISTS) },
                    onOpenHistory = { go(LibraryPage.HISTORY) },
                    onOpenSubscriptions = { go(LibraryPage.SUBSCRIPTIONS) },
                    onOpenAccount = { go(LibraryPage.ACCOUNT) },
                    onOpenStats = { go(LibraryPage.STATS) },
                    onOpenDownloads = { go(LibraryPage.DOWNLOADS) },
                    onOpenKidTv = { go(LibraryPage.KID_TV) },
                    onOpenTrip = { go(LibraryPage.TRIP) },
                    onOpenPhoneMedia = { go(LibraryPage.PHONE_MEDIA) },
                    onOpenLongOnes = { go(LibraryPage.LONG_ONES) },
                    onOpenNewFromPhones = { go(LibraryPage.NEW_FROM_PHONES) },
                    onOpenKidsCorner = { go(LibraryPage.KIDS_CORNER) },
                    onOpenKaraoke = { go(LibraryPage.KARAOKE) },
                    onOpenStarred = { openPlaylistId = STARRED_PLAYLIST.value },
                    onOpenGroup = { openGroupId = it },
                    onOpenJellyfin = { go(LibraryPage.JELLYFIN) }.takeIf { container.jellyfin != null },
                    modifier = modifier,
                )
            }) { open ->
                LibraryPageContent(
                    container,
                    open,
                    onBack = home,
                    downloadsSection = downloadsSection,
                    onDownloadsSection = { downloadsSection = it.name },
                    onOpenPlaylist = { openPlaylistId = it },
                    modifier = modifier,
                )
            }
        }) { open ->
            LocalPlaylistDetailScreen(container, open, onBack = { openPlaylistId = null }, modifier = modifier)
        }
    }) { id -> GroupScreen(container, id, onBack = { openGroupId = null }, modifier = modifier) }
}

@Composable
private fun LibraryHome(
    container: AppContainer,
    onOpenPlaylists: () -> Unit,
    onOpenHistory: () -> Unit,
    onOpenSubscriptions: () -> Unit,
    onOpenAccount: () -> Unit,
    onOpenStats: () -> Unit,
    onOpenDownloads: () -> Unit,
    onOpenStarred: () -> Unit,
    onOpenGroup: (String) -> Unit,
    onOpenJellyfin: (() -> Unit)?,
    onOpenKidTv: () -> Unit,
    onOpenTrip: () -> Unit,
    onOpenPhoneMedia: () -> Unit,
    onOpenLongOnes: () -> Unit,
    onOpenNewFromPhones: () -> Unit,
    onOpenKidsCorner: () -> Unit,
    onOpenKaraoke: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val groupList by container.sourceGroupStore.observeGroups().collectAsStateWithLifecycle(initialValue = emptyList())
    val news by container.groupNews.states.collectAsStateWithLifecycle()
    val groupScope = rememberCoroutineScope()
    val viewModel: LibraryViewModel = viewModel(factory = LibraryViewModel.factory(container))
    val downloaded by viewModel.downloaded.collectAsStateWithLifecycle()
    val inProgress by viewModel.inProgress.collectAsStateWithLifecycle()
    val failed by viewModel.failed.collectAsStateWithLifecycle()
    val homeView by container.homeDownloads.view.collectAsStateWithLifecycle()
    val albums by viewModel.albums.collectAsStateWithLifecycle()
    val alarmsView by container.dailyAlarms.view.collectAsStateWithLifecycle()
    val carryOnModel: CarryOnViewModel = viewModel(factory = CarryOnViewModel.factory(container))
    val played by carryOnModel.history.collectAsStateWithLifecycle()
    val playStates = LocalPlayStates.current
    val carryOnItems by remember(played, playStates) {
        derivedStateOf { carryOn(played) { playStates.value[it] ?: PlayState.Unplayed } }
    }
    LaunchedEffect(carryOnItems.map { it.playable.item.id }) {
        Diag.log(
            "library",
            "dewidebug the Carry on row shows ${carryOnItems.size} of ${played.size} played item(s): " +
                carryOnItems.joinToString { "${it.playable.item.id.value}@${it.progress.positionMs}ms" },
        )
    }
    val context = LocalContext.current
    val nextAlarm = remember(alarmsView) { container.dailyAlarms.board().nextToRing }
    val resources = LocalResources.current
    val alarmsDetail = nextAlarm?.let {
        val day = resources.dayPhrase(it.date, container.dailyAlarms.localNow().toLocalDate())
        stringResource(R.string.alarms_tile_next, DailyAlarmNotifications.hhmm(it.time), "$day · ${it.label}")
    } ?: stringResource(R.string.alarms_tile_none)
    LibraryHub(
        onOpenPlaylists = onOpenPlaylists,
        onOpenHistory = onOpenHistory,
        onOpenSubscriptions = onOpenSubscriptions,
        onOpenAccount = onOpenAccount,
        onOpenStats = onOpenStats,
        onOpenDownloads = onOpenDownloads,
        onOpenStarred = onOpenStarred,
        modifier = modifier,
        jellyfin = LibraryJellyfin(onOpenJellyfin),
        report = { ReportOnTop(container) },
        kidTv = {
            LibraryTiles(
                container,
                onOpenKidTv,
                onOpenPhoneMedia,
                onOpenTrip,
                onOpenLongOnes,
                onOpenNewFromPhones,
            )
        },
        kidsCorner = { SingAndPlayTiles(container, onOpenKaraoke, onOpenKidsCorner) },
        downloads = downloadsSummary(downloaded.size, inProgress, failed, homeView.liveJobs),
        carryOn = LibraryCarryOn(carryOnItems, carryOnModel::play),
        phoneAlbums = PhoneAlbums(albums, { askWhereToPlay(container, viewModel, it) }, viewModel::deleteAlbum),
        alarms = LibraryAlarms(alarmsDetail) {
            Diag.log("library", "dewidebug alarms tile opened the alarms page")
            context.startActivity(DailyAlarmsActivity.intent(context))
        },
        clock = libraryClock(container.clock),
        groups = LibraryGroups(
            groups = groupList.map {
                LibraryGroup(it.id.value, it.name, it.members.size, news[it.id.value]?.fresh?.size ?: 0)
            },
            onOpen = { id ->
                Diag.log("library", "group $id opened from its tile")
                onOpenGroup(id)
            },
            onCreate = { name ->
                groupScope.launch {
                    val id = container.sourceGroupStore.create(name)
                    Diag.log("library", "group \"$name\" (${id.value}) created from the Library; opening it")
                    onOpenGroup(id.value)
                }
            },
        ),
    )
}

@Suppress("CyclomaticComplexMethod")
@Composable
private fun LibraryPageContent(
    container: AppContainer,
    open: LibraryPage,
    onBack: () -> Unit,
    downloadsSection: String?,
    onDownloadsSection: (DownloadsSection) -> Unit,
    onOpenPlaylist: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    when (open) {
        LibraryPage.PLAYLISTS -> LocalPlaylistsScreen(
            container,
            onBack = onBack,
            onOpen = { onOpenPlaylist(it.value) },
            modifier = modifier,
        )
        LibraryPage.HISTORY -> PlayHistoryScreen(container, onBack = onBack, modifier = modifier)
        LibraryPage.SUBSCRIPTIONS -> AllSubscriptionsScreen(container, onBack = onBack, modifier = modifier)
        LibraryPage.ACCOUNT -> AccountScreen(container, modifier = modifier, onBack = onBack)
        LibraryPage.STATS -> StatsScreen(container, onBack = onBack, modifier = modifier)
        LibraryPage.DOWNLOADS -> DownloadsScreen(
            container,
            onBack = onBack,
            section = downloadsSection?.let { name -> DownloadsSection.entries.firstOrNull { it.name == name } },
            onSection = onDownloadsSection,
            modifier = modifier,
        )
        LibraryPage.JELLYFIN -> JellyfinScreen(container, onBack = onBack, modifier = modifier)
        LibraryPage.KID_TV -> KidTvScreen(container, onBack = onBack, modifier = modifier)
        LibraryPage.KIDS_CORNER -> KidsCornerScreen(container, onBack = onBack, modifier = modifier)
        LibraryPage.KARAOKE -> KaraokeScreen(container, onBack = onBack, modifier = modifier)
        LibraryPage.TRIP -> TripScreen(container, onBack = onBack, modifier = modifier)
        LibraryPage.PHONE_MEDIA -> PhoneMediaScreen(container, onBack = onBack, modifier = modifier)
        LibraryPage.LONG_ONES -> LongOnesScreen(container, onBack = onBack, modifier = modifier)
        LibraryPage.NEW_FROM_PHONES -> NewFromPhonesScreen(container, onBack = onBack, modifier = modifier)
        LibraryPage.HOME -> Unit
    }
}

@Composable
private fun DownloadsScreen(
    container: AppContainer,
    onBack: () -> Unit,
    section: DownloadsSection?,
    onSection: (DownloadsSection) -> Unit,
    modifier: Modifier = Modifier,
) {
    val viewModel: LibraryViewModel = viewModel(factory = LibraryViewModel.factory(container))
    val downloaded by viewModel.downloaded.collectAsStateWithLifecycle()
    val inProgress by viewModel.inProgress.collectAsStateWithLifecycle()
    val failed by viewModel.failed.collectAsStateWithLifecycle()
    val storage by viewModel.storage.collectAsStateWithLifecycle()
    val sort by viewModel.sortOrder.collectAsStateWithLifecycle()
    val cleanup by viewModel.cleanup.collectAsStateWithLifecycle()
    val addToPlaylist = rememberPlaylistAdder(container)
    val homeView by container.homeDownloads.view.collectAsStateWithLifecycle()
    val waiting by container.homeDownloads.waiting.collectAsStateWithLifecycle()
    val homeStorage by container.homeDownloads.storage.collectAsStateWithLifecycle()
    val mobileData by container.mobileData.state.collectAsStateWithLifecycle()
    LaunchedEffect(Unit) { container.homeDownloads.refresh("the Downloads page opened") }

    val scope = rememberCoroutineScope()
    val cancel = container.downloadCancel
    DownloadsContent(
        downloaded = downloaded,
        inProgress = inProgress,
        failed = failed,
        onCancel = { cancel.cancel(it, "the Downloads page") },
        onCancelMany = { cancel.cancel(it, "a group on the Downloads page") },
        onCancelAll = { scope.launch { cancel.cancelEverything("the Downloads page's Cancel all") } },
        onRetry = viewModel::retry,
        onDismiss = viewModel::dismiss,
        storage = storage,
        sort = sort,
        onBack = onBack,
        onPlay = viewModel::play,
        onDelete = viewModel::delete,
        onAddToPlaylist = { addToPlaylist(it.item) },
        onSetSort = viewModel::setSort,
        modifier = modifier,
        cleanup = Cleanup(cleanup, viewModel::deleteSuggested),
        sections = Sections(
            section,
            onSection,
            viewModel::retryAll,
            viewModel::clearFailed,
            onHandOff = handOffTo(container),
            onRetryMany = viewModel::retryMany,
        ),
        home = HomeSection(
            available = container.homeDownloads.available,
            jobs = homeView.jobs.sortedBy { it.state.ordinal },
            heard = homeView.heard,
            waiting = waiting,
            onWithdraw = container.homeDownloads::withdraw,
            onCancel = container.homeDownloads::cancel,
            onStop = { cancel.cancel(it, "a Pi row on the Downloads page") },
            onRetry = container.homeDownloads::retry,
            onRetryMany = container.homeDownloads::retryMany,
            onCopy = container.homeDownloads::copyNow,
            onMove = container.homeDownloads::moveToPhone,
            storage = homeStorage,
            onPlay = viewModel::playFromHome,
        ),
        mobileBytesToday = mobileData.takeIf { it.day == LocalDate.now() && it.bytes > 0 }?.bytes,
    )
}

@Composable
internal fun DownloadsContent(
    downloaded: List<LibraryViewModel.Entry>,
    /** Downloads running right now — shown above the finished ones, newest progress first. */
    inProgress: List<LibraryViewModel.InProgress>,
    failed: List<LibraryViewModel.Failed>,
    storage: StorageUsage,
    sort: DownloadSort,
    onBack: () -> Unit,
    onPlay: (LibraryViewModel.Entry) -> Unit,
    onDelete: (LibraryViewModel.Entry) -> Unit,
    onCancel: (MediaItemId) -> Unit,
    onCancelAll: () -> Unit,
    onRetry: (MediaItemId) -> Unit,
    onDismiss: (MediaItemId) -> Unit,
    onAddToPlaylist: (LibraryViewModel.Entry) -> Unit,
    onSetSort: (DownloadSort) -> Unit,
    modifier: Modifier = Modifier,
    cleanup: Cleanup = Cleanup(),
    sections: Sections = Sections(),
    home: HomeSection = HomeSection(),
    onCancelMany: (Collection<MediaItemId>) -> Unit = { ids -> ids.forEach(onCancel) },
    mobileBytesToday: Long? = null,
) {
    CountRecompositions(DOWNLOADS_PAGE)
    val stoppedAll = failed.filter { it.retry == null }
    val stopped = stoppedAll.size
    val running = remember(inProgress, failed, home.live) { runningDownloads(inProgress, failed, home.live) }
    val active = running.active
    val retryRows = running.retrying
    val runningCount = running.count
    val atHomeIdle = home.listed.size + home.waiting.size
    val finishedByHash = remember(downloaded, home.jobs, active, retryRows) {
        val finished = downloaded.map { it.item.id.value } +
            home.jobs.filter { it.state == HomeJobState.DONE }.map { it.id }
        finishedOutside(finished, active.map { it.id.value } + retryRows.map { it.id.value })
    }
    val listState = rememberLazyListState()
    val place = remember(listState) { ListPlace(listState) }
    val groups = GroupContext(rememberOpenGroups(), finishedByHash, place)
    val openNow = groups.open.keys()
    SideEffect { place.drawn(openNow) }
    var chosen by rememberSaveable(sections.current) { mutableStateOf(sections.current?.name) }
    val current = chosen?.let { name -> DownloadsSection.entries.firstOrNull { it.name == name } }
        ?: defaultSection(runningCount, stopped, downloaded.size)
    var reviewing by rememberSaveable { mutableStateOf<CleanupGroup?>(null) }
    val listFilter = rememberListFilter("downloads")
    val itemFilters = rememberItemFilters("downloads")
    val shown = listFilter.filter(downloaded.filteredByItems(itemFilters.value) { it.item }, { it.item.searchableText })
    val lists = activeLists(active, retryRows, stoppedAll, home, groups)
    val slides = headersSlide()
    val actions: @Composable () -> Unit = {
        DownloadsActions(
            current,
            SectionCounts(runningCount, stopped, downloaded.size, atHomeIdle, home.available),
            lists,
            sections,
            onThePhone = {
                val addedKnown = downloaded.addedKnown { it.media.downloadedAt }
                OnThePhoneTools(listFilter, itemFilters, shown.size, downloaded.size, sort, addedKnown, onSetSort)
            },
        ) {
            chosen = it.name
            listState.requestScrollToItem(0)
            sections.onSection(it)
        }
    }
    val sum = sumNow(running, stoppedAll, home.live, storage.freeBytes, mobileBytesToday)
    val opened = rememberOpenedDetails()
    CompositionLocalProvider(LocalOpensDetails provides opened.open) {
        Column(modifier = modifier.fillMaxSize()) {
            SelectableMediaList("downloads", downloaded, shown, { it.item }, Modifier.weight(1f)) {
                Column(Modifier.fillMaxSize()) {
                    BackHeader(stringResource(R.string.library_downloads), onBack)
                    if (slides) Column(Modifier.scrollsAway().fillMaxWidth()) { actions() }
                    LazyColumn(modifier = Modifier.weight(1f).fillMaxWidth(), state = listState) {
                        if (!slides) item(key = "actions") { Column(Modifier.fillMaxWidth()) { actions() } }
                        downloadsSum(sum)
                        activeBody(
                            current,
                            lists,
                            sections,
                            Handlers(onCancel, onCancelAll, onRetry, onDismiss, onCancelMany),
                        )
                        if (current != DownloadsSection.ON_THE_PHONE) {
                            Unit
                        } else if (downloaded.isEmpty()) {
                            item { DownloadsEmpty() }
                        } else {
                            item { StorageSummary(storage) }
                            cleanupSection(cleanup) { reviewing = it }
                            filterOutcome(listFilter, shown.size, downloaded.size)
                            finishedRows(shown, groups) { FinishedRow(it, onPlay, onDelete, onAddToPlaylist) }
                        }
                    }
                }
            }
        }
    }
    OpenedDetailsSheet(opened, EveryDownload(running, stoppedAll, downloaded, home, onRetry))
    CleanupReviewOf(cleanup, reviewing, downloaded) { reviewing = null }
}

private fun LazyListScope.finishedRows(
    shown: List<LibraryViewModel.Entry>,
    groups: GroupContext,
    row: @Composable (LibraryViewModel.Entry) -> Unit,
) = foldedRows(
    list = shown,
    section = "finished",
    context = groups,
    keyOf = { it.item.id.value },
    titleOf = { it.item.author },
    kindOf = { it.item.contentKind },
    row = row,
)

@Composable
private fun FinishedRow(
    entry: LibraryViewModel.Entry,
    onPlay: (LibraryViewModel.Entry) -> Unit,
    onDelete: (LibraryViewModel.Entry) -> Unit,
    onAddToPlaylist: (LibraryViewModel.Entry) -> Unit,
) {
    MediaItemRow(
        item = entry.item,
        subtitleLines = rowFacts(entry.item, entry.media.pillar) +
            listOfNotNull(
                fileLineOf(entry.media.state.told(entry.media.pillar, downloadFactsOf(entry.item.id))),
                stringResource(R.string.download_locked_row)
                    .takeIf { isDownloadLocked(entry.item.id) },
            ),
        downloadState = entry.media.state,
        pillar = entry.media.pillar,
        onPlay = { onPlay(entry) },
        onDownload = { },
        onDeleteDownload = { onDelete(entry) },
        onAddToPlaylist = { onAddToPlaylist(entry) },
    )
}

/**
 * What the downloads are costing, under the section heading. The queue downloads
 * everything in it automatically, so the app can fill a disk without being asked —
 * a number that only shows up once the phone complains has arrived too late.
 */
@Composable
internal fun StorageSummary(
    storage: StorageUsage,
    @StringRes usedRes: Int = R.string.library_storage,
    @StringRes usedAndFreeRes: Int = R.string.library_storage_with_free,
) {
    val used = formatBytes(storage.usedBytes)
    val text = storage.freeBytes
        ?.let { stringResource(usedAndFreeRes, used, formatBytes(it)) }
        ?: stringResource(usedRes, used)
    Column(modifier = Modifier.padding(start = 20.dp, end = 20.dp, bottom = 8.dp)) {
        Text(
            text = text,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        storage.freeBytes?.let { free ->
            val total = storage.usedBytes + free
            if (total > 0) {
                LinearProgressIndicator(
                    progress = { (storage.usedBytes.toFloat() / total).coerceIn(MIN_METER, 1f) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 6.dp)
                        .height(6.dp)
                        .clip(CircleShape),
                    trackColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                    gapSize = 0.dp,
                    drawStopIndicator = {},
                )
            }
        }
    }
}

@Composable
private fun DownloadsEmpty() {
    Column(Modifier.fillMaxWidth().padding(32.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Icon(
            Icons.Outlined.CollectionsBookmark,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            text = stringResource(R.string.library_empty_headline),
            style = MaterialTheme.typography.titleMedium,
            modifier = Modifier.padding(top = 8.dp),
        )
        Text(
            text = stringResource(R.string.library_empty_supporting),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Preview(showBackground = true)
@Composable
private fun LibraryScreenPreview() {
    TotumTheme { LibraryScreen(FakeAppContainer()) }
}

/**
 * A download that stopped without finishing, with the reason and a way to act on it.
 *
 * These had nowhere to be shown: the Library listed finished and in-flight downloads, so a failure
 * disappeared from the UI entirely while its row sat in the database. Someone expecting an episode
 * on a plane would find no episode and no explanation.
 */
@Composable
private fun FailedRow(
    entry: LibraryViewModel.Failed,
    onRetry: () -> Unit,
    onDismiss: () -> Unit,
    onHandOff: (() -> Unit)? = null,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .rowCard(
                MaterialTheme.colorScheme.errorContainer.copy(alpha = FAILED_CARD_ALPHA),
                MaterialTheme.shapes.large
            )
            .padding(start = 16.dp, end = 4.dp, top = 12.dp, bottom = 4.dp),
    ) {
        DownloadCardHeader(entry.item)
        Text(
            // The reason verbatim. A generic "download failed" would hide the difference between
            // "members only", "no space" and "the home server was not there", which are the three
            // things worth telling apart.
            text = entry.reason,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.error,
            modifier = Modifier.padding(top = 2.dp),
        )
        val told = entry.told(downloadFactsOf(entry.id))
        DownloadFactsLine(entry.id, told)
        FlowRow {
            val again =
                if (entry.fetchesAnyway) R.string.downloads_fetch_anyway else R.string.downloads_retry
            TextButton(onClick = onRetry) { Text(stringResource(again)) }
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.downloads_remove_failed)) }
            DownloadDetailsButton(entry.item, told)
        }
        if (onHandOff != null) {
            TextButton(onClick = onHandOff) { Text(stringResource(R.string.downloads_hand_off_home)) }
        }
    }
}

/**
 * One download in flight: a bar you can watch, a percentage you can read, and a way to stop it.
 *
 * The bar and the percentage are deliberately BOTH. A bar alone cannot be read out or compared
 * between two rows, and a percentage alone gives no sense of movement — and the whole complaint
 * was that nothing on screen said anything was happening. Indeterminate when the server sends no
 * length, rather than a bar frozen at zero pretending to be stuck.
 */
@Composable
private fun DownloadingRow(active: ActiveDownload, onCancel: () -> Unit, onRetryNow: () -> Unit) {
    val fraction = active.fraction
    val fromPi = comesFromPi(active.id)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .rowCard(MaterialTheme.colorScheme.surfaceContainerLow, MaterialTheme.shapes.large)
            .padding(start = 16.dp, end = 4.dp, top = 8.dp, bottom = 4.dp),
    ) {
        DownloadCardHeader(active.item, status = transferText(active.transferWords(fromPi))) {
            IconButton(onClick = onCancel) {
                Icon(
                    imageVector = Icons.Filled.Close,
                    contentDescription = stringResource(R.string.downloads_cancel),
                )
            }
        }
        if (fraction != null) {
            LinearProgressIndicator(
                progress = { fraction },
                modifier = Modifier.fillMaxWidth().padding(top = 6.dp),
            )
        } else {
            LinearProgressIndicator(modifier = Modifier.fillMaxWidth().padding(top = 6.dp))
        }
        val told = active.told(downloadFactsOf(active.id), fromPi)
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.weight(1f)) { DownloadFactsLine(active.id, told) }
            DownloadDetailsIcon(active.item, told)
        }
        if (active is ActiveDownload.OnPhone && active.entry.state.phase.isPaused) {
            TextButton(onClick = onRetryNow) { Text(stringResource(R.string.downloads_retry_now)) }
        }
    }
}

private const val MIN_METER = 0.02f
private const val FAILED_CARD_ALPHA = 0.35f

/**
 * What is being fetched right now, with a way to stop it.
 *
 * Its own function because [DownloadsContent] grew past what one function should hold once downloads
 * became manageable rather than merely visible — and because each section is now a separate idea.
 */
internal fun LazyListScope.runningSection(
    inProgress: List<Folded<ActiveDownload>>,
    groups: GroupContext,
    onCancel: (MediaItemId) -> Unit,
    onCancelMany: (Collection<MediaItemId>) -> Unit,
    onCancelAll: () -> Unit,
    onRetryNow: (MediaItemId) -> Unit = {},
) {
    if (inProgress.isNotEmpty()) {
        val files = inProgress.fileCount()
        item {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth().padding(start = 20.dp, end = 4.dp, top = 16.dp, bottom = 4.dp),
            ) {
                Text(
                    text = pluralStringResource(R.plurals.library_downloading_now, files, files),
                    style = MaterialTheme.typography.titleLarge,
                    modifier = Modifier.weight(1f),
                )
                // Only offered when there is more than one, because with a single download
                // running it is the same action as the button on the row itself.
                if (files > 1) {
                    TextButton(onClick = onCancelAll) {
                        Text(stringResource(R.string.downloads_cancel_all))
                    }
                }
            }
        }
        foldedRows(
            rows = inProgress,
            section = "downloading",
            context = groups,
            keyOf = { it.id.value },
            group = { group, spot -> ActiveGroupCard(group, spot, groups, onCancelMany) },
            row = { active ->
                DownloadingRow(active, onCancel = { onCancel(active.id) }, onRetryNow = { onRetryNow(active.id) })
            },
        )
    }
}

/** What did not finish, and why — see [FailedRow]. */
internal fun LazyListScope.failedSection(
    failed: List<LibraryViewModel.Failed>,
    onRetry: (MediaItemId) -> Unit,
    onDismiss: (MediaItemId) -> Unit,
    groups: GroupContext = GroupContext(),
    onHandOff: ((LibraryViewModel.Failed) -> Unit)? = null,
    onRetryMany: ((Collection<MediaItemId>) -> Unit)? = null,
) {
    if (failed.isNotEmpty()) {
        item {
            Text(
                text = stringResource(R.string.downloads_failed_section),
                style = MaterialTheme.typography.titleLarge,
                modifier = Modifier.padding(start = 20.dp, end = 16.dp, top = 16.dp, bottom = 4.dp),
            )
        }
        foldedRows(
            list = failed,
            section = "failed",
            context = groups,
            keyOf = { it.id.value },
            titleOf = { it.item.author },
            kindOf = { it.item.contentKind },
            tint = { MaterialTheme.colorScheme.errorContainer.copy(alpha = FAILED_CARD_ALPHA) },
            onRetryMany = onRetryMany,
            row = { entry ->
                FailedRow(
                    entry,
                    onRetry = { onRetry(entry.id) },
                    onDismiss = { onDismiss(entry.id) },
                    onHandOff = onHandOff?.takeIf { entry.canGoHome }?.let { handOff -> { handOff(entry) } },
                )
            },
        )
    }
}
