package com.dewijones92.totum.ui.library

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.Stable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.res.stringResource
import com.dewijones92.totum.R
import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.data.backup.titleOf
import com.dewijones92.totum.data.backup.toPlayable
import com.dewijones92.totum.data.home.HomeJob
import com.dewijones92.totum.data.home.addedAtEpochMs
import com.dewijones92.totum.domain.ItemFilters
import com.dewijones92.totum.domain.ItemShields
import com.dewijones92.totum.domain.MediaItem
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.SourceId
import com.dewijones92.totum.domain.fuzzyFiltered
import com.dewijones92.totum.domain.searchableText
import com.dewijones92.totum.ui.common.FilterToggle
import com.dewijones92.totum.ui.common.ListFilter
import com.dewijones92.totum.ui.common.SectionHeaderWithSortOptions
import com.dewijones92.totum.ui.common.filter
import com.dewijones92.totum.ui.common.filteredByItems
import com.dewijones92.totum.ui.common.rememberItemFilters
import com.dewijones92.totum.ui.common.rememberListFilter

internal val DownloadSortSaver = Saver<MutableState<DownloadSort?>, Int>(
    save = { DownloadSort.ALL.indexOf(it.value) },
    restore = { mutableStateOf<DownloadSort?>(DownloadSort.ALL.getOrNull(it)) },
)

@Stable
class DownloadsTools internal constructor(
    val filter: ListFilter,
    private val sort: MutableState<DownloadSort?>,
    val sorts: List<DownloadSort>,
    private val addedKnown: Boolean = false,
) {
    val current: DownloadSort get() = DownloadSort.effective(sort.value, addedKnown)

    fun select(chosen: DownloadSort) {
        sort.value = chosen
    }
}

@Composable
internal fun rememberDownloadsTools(
    place: String,
    addedKnown: Boolean = false,
    sorts: List<DownloadSort> = DownloadSort.offered(addedKnown),
): DownloadsTools {
    val sort = rememberSaveable(place, saver = DownloadSortSaver) { mutableStateOf<DownloadSort?>(null) }
    return DownloadsTools(rememberListFilter(place), sort, sorts, addedKnown)
}

@Composable
internal fun <T> DownloadsTools.applyTo(
    items: List<T>,
    item: (T) -> MediaItem,
    size: (T) -> Long = { 0L },
    added: ((T) -> Long?)? = null,
): List<T> = filter.filter(
    current.sortedBy(items, item, size, added),
    fields = { item(it).searchableText },
    sizeBytes = { size(it).takeIf { bytes -> bytes > 0L } },
)

internal fun <T> DownloadsTools.alsoApply(items: List<T>, item: (T) -> MediaItem, size: (T) -> Long = { 0L }): List<T> =
    current.sortedBy(items, item, size).fuzzyFiltered(
        filter.query,
        sizeBytes = { size(it).takeIf { bytes -> bytes > 0L } },
    ) { item(it).searchableText }

internal fun <T> List<T>.addedKnown(time: (T) -> Any?): Boolean = isEmpty() || any { time(it) != null }

internal fun DownloadSort.sortedHomeJobs(jobs: List<HomeJob>): List<HomeJob> =
    sortedBy(jobs, item = HomeJob::mediaItem, size = { it.totalBytes ?: it.bytes }, added = HomeJob::addedAtEpochMs)

@Composable
internal fun DownloadsTools.applyToHomeJobs(jobs: List<HomeJob>): List<HomeJob> =
    filter.filter(
        current.sortedHomeJobs(jobs),
        fields = { it.mediaItem().searchableText },
        sizeBytes = { (it.totalBytes ?: it.bytes).takeIf { bytes -> bytes > 0L } },
    )

internal fun failedSorts(): List<DownloadSort> = DownloadSort.offered(
    addedKnown = false
).filterIsInstance<DownloadSort.ByItem>()

internal class DownloadedFilter(
    val listFilter: ListFilter,
    val itemFilters: MutableState<ItemFilters>,
    val shown: List<LibraryViewModel.Entry>,
)

@Composable
internal fun rememberDownloadedFilter(downloaded: List<LibraryViewModel.Entry>): DownloadedFilter {
    val listFilter = rememberListFilter("downloads")
    val itemFilters = rememberItemFilters("downloads")
    val shown = listFilter.filter(
        downloaded.filteredByItems(itemFilters.value) { it.item },
        { it.item.searchableText },
        sizeBytes = { it.sizeBytes.takeIf { bytes -> bytes > 0L } },
    )
    return DownloadedFilter(listFilter, itemFilters, shown)
}

internal class SectionView(val tools: DownloadsTools, val total: Int, val shown: Int, val title: String)

@Composable
internal fun DownloadsListHeader(
    title: String,
    filter: ListFilter,
    total: Int,
    sorts: List<DownloadSort>,
    current: DownloadSort,
    onSelect: (DownloadSort) -> Unit,
    filters: ItemFilters? = null,
    onFilters: ((ItemFilters) -> Unit)? = null,
) {
    SectionHeaderWithSortOptions(
        title = title,
        options = sorts,
        current = current,
        label = { it.labelRes },
        onSelect = onSelect,
        extraActions = { FilterToggle(filter, total) },
        filters = filters,
        onFilters = onFilters,
    )
}

@Composable
internal fun DownloadsListHeader(title: String, tools: DownloadsTools, total: Int) =
    DownloadsListHeader(title, tools.filter, total, tools.sorts, tools.current, tools::select)

internal fun HomeJob.mediaItem(): MediaItem = item.toPlayable()?.item ?: MediaItem(
    id = MediaItemId(id),
    sourceId = SourceId("home"),
    title = ItemShields.titleOf(item),
    publishedAt = null,
    duration = null,
)

@Composable
internal fun activeLists(
    inProgress: List<ActiveDownload>,
    retrying: List<RetryRow>,
    stopped: List<LibraryViewModel.Failed>,
    home: HomeSection,
    groups: GroupContext,
): ActiveLists {
    val progressTools = rememberDownloadsTools("downloads in progress")
    val failedTools = rememberDownloadsTools("downloads failed", sorts = failedSorts())
    val atHome = home.listed
    val homeAddedKnown = atHome.addedKnown { it.addedAtEpochMs }
    val homeTools = rememberDownloadsTools("downloads at home", addedKnown = homeAddedKnown)
    val running = progressTools.applyTo(inProgress, { it.item }, { it.bytes })
    val retryingShown = progressTools.alsoApply(retrying, { it.item })
    val stoppedShown = failedTools.applyTo(stopped, { it.item })
    val jobs = homeTools.applyToHomeJobs(atHome)
    val untimed = atHome.count { it.addedAtEpochMs == null }
    val liveness = if (home.stale) {
        "home was last heard at ${home.heard.heardAtEpochMs}, so every row is listed here as " +
            "last heard and none is counted as running"
    } else {
        "home is live"
    }
    LaunchedEffect(homeTools.current, atHome.size, home.jobs.size, untimed, home.stale) {
        Diag.log(
            "downloads",
            "dewidebug the Pi section is ordered by ${homeTools.current}; ${atHome.size} job(s) listed here and " +
                "${home.jobs.size - atHome.size} running or retrying shown under In progress, " +
                "$untimed with no queued or finished time (added times known=$homeAddedKnown); $liveness",
        )
    }
    return ActiveLists(
        active = running,
        retrying = retryingShown,
        stopped = stoppedShown,
        groups = groups,
        home = HomeSection(
            available = home.available,
            jobs = jobs,
            onCancel = home.onCancel,
            onRetry = home.onRetry,
            onRetryMany = home.onRetryMany,
            onCopy = home.onCopy,
            onMove = home.onMove,
            onPlay = home.onPlay,
            storage = home.storage,
            onStop = home.onStop,
            heard = home.heard,
            waiting = home.waiting,
            onWithdraw = home.onWithdraw,
        ),
        progress = SectionView(
            progressTools,
            inProgress.size + retrying.size,
            running.size + retryingShown.size,
            stringResource(R.string.downloads_in_progress_title),
        ),
        failed = SectionView(
            failedTools,
            stopped.size,
            stoppedShown.size,
            stringResource(R.string.downloads_failed_title)
        ),
        atHome = SectionView(
            homeTools,
            atHome.size + home.waiting.size,
            jobs.size + home.waiting.size,
            stringResource(R.string.downloads_at_home_title),
        ),
    )
}
