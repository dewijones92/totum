package com.dewijones92.totum.ui.library

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.dewijones92.totum.R
import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.domain.ItemFilters
import com.dewijones92.totum.downloads.DownloadsSection
import com.dewijones92.totum.ui.common.FilterField
import com.dewijones92.totum.ui.common.ListFilter
import com.dewijones92.totum.ui.common.filterOutcome

internal class SectionCounts(
    val running: Int,
    val failed: Int,
    val onThePhone: Int,
    val atHome: Int,
    val homeAvailable: Boolean,
)

/**
 * What acts on a whole section of Downloads: which section it is, its sort and filter, and for the failed ones Try all
 * again and Clear.
 *
 * They stand above the list, in the page's own header (ADR 198), as in the queue. The list has cards of its own that
 * stay at the top, and it can hold only one thing there (ADR 326).
 */
@Composable
internal fun DownloadsActions(
    current: DownloadsSection,
    counts: SectionCounts,
    lists: ActiveLists,
    sections: Sections,
    onThePhone: @Composable () -> Unit,
    onSection: (DownloadsSection) -> Unit,
) {
    SectionChips(
        current,
        counts.running,
        counts.failed,
        counts.onThePhone,
        counts.atHome.takeIf { counts.homeAvailable },
    ) {
        Diag.log("downloads", "section ${it.name.lowercase()} chosen")
        onSection(it)
    }
    when (current) {
        DownloadsSection.IN_PROGRESS -> {
            if (lists.home.stale) HomeHeardLine(lists.home.heard)
            SectionTools(lists.progress)
        }
        DownloadsSection.FAILED -> {
            SectionTools(lists.failed)
            if (lists.failed.total > 0) FailedActions(lists.failed.total, sections)
        }
        DownloadsSection.ON_THE_PHONE -> onThePhone()
        DownloadsSection.AT_HOME -> SectionTools(lists.atHome)
    }
}

@Composable
internal fun OnThePhoneTools(
    filter: ListFilter,
    itemFilters: MutableState<ItemFilters>,
    shown: Int,
    total: Int,
    sort: DownloadSort,
    addedKnown: Boolean,
    onSetSort: (DownloadSort) -> Unit,
) {
    if (total == 0) return
    DownloadsListHeader(
        title = stringResource(R.string.downloads_on_the_phone),
        filter = filter,
        total = total,
        sorts = DownloadSort.offered(addedKnown),
        current = DownloadSort.effective(sort, addedKnown),
        onSelect = onSetSort,
        filters = itemFilters.value,
        onFilters = { itemFilters.value = it },
    )
    FilterField(filter, shown, total, hosted = true)
}

@Composable
private fun SectionTools(view: SectionView) {
    if (view.total == 0) return
    DownloadsListHeader(view.title, view.tools, view.total)
    FilterField(view.tools.filter, view.shown, view.total, hosted = true)
}

internal fun LazyListScope.sectionOutcome(view: SectionView) {
    if (view.total > 0) filterOutcome(view.tools.filter, view.shown, view.total)
}

@Composable
private fun FailedActions(count: Int, sections: Sections) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp),
    ) {
        TextButton(onClick = sections.onRetryAll, modifier = Modifier.testTag(DOWNLOADS_RETRY_ALL_TAG)) {
            Text(stringResource(R.string.downloads_retry_all, count))
        }
        TextButton(onClick = sections.onClearFailed, modifier = Modifier.testTag(DOWNLOADS_CLEAR_FAILED_TAG)) {
            Text(stringResource(R.string.downloads_clear_failed))
        }
    }
}
