package com.dewijones92.totum.ui.whatsnew

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.dewijones92.totum.R
import com.dewijones92.totum.data.update.WhatsNewFilter
import com.dewijones92.totum.data.update.availableFilters
import com.dewijones92.totum.data.update.byDay
import com.dewijones92.totum.data.update.filterCounts
import com.dewijones92.totum.data.update.matches
import com.dewijones92.totum.di.AppContainer
import com.dewijones92.totum.operations.showing
import com.dewijones92.totum.ui.common.BackHeader
import com.dewijones92.totum.ui.common.ChangeRow
import com.dewijones92.totum.ui.common.Opener
import com.dewijones92.totum.ui.devices.SectionTitle
import com.dewijones92.totum.update.WhatsNewPage
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

/** Every change this phone knows of, the newest day first (ADR 356). */
@Composable
fun WhatsNewScreen(container: AppContainer, onBack: () -> Unit, modifier: Modifier = Modifier) {
    val whatsNew = container.whatsNew
    val page = whatsNew?.page?.collectAsStateWithLifecycle()?.value ?: WhatsNewPage()
    val resources = LocalResources.current
    var asked by remember { mutableIntStateOf(0) }
    LaunchedEffect(whatsNew, asked) {
        whatsNew?.openPage { ask ->
            container.operations.showing("whats-new", resources.getString(R.string.whats_new_strip)) { ask() }
        }
    }
    WhatsNewContent(page, onBack, onTryAgain = { asked++ }, modifier)
}

@Composable
internal fun WhatsNewContent(
    page: WhatsNewPage,
    onBack: () -> Unit,
    onTryAgain: () -> Unit,
    modifier: Modifier = Modifier,
    zone: ZoneId = ZoneId.systemDefault(),
    today: LocalDate = LocalDate.now(zone),
) {
    val changes = page.changes.orEmpty()
    val noticeable = remember(changes) { changes.filter { it.noticeable } }
    val counts = remember(noticeable) { noticeable.filterCounts() }
    val filters = remember(noticeable) { noticeable.availableFilters() }
    var selected by rememberSaveable { mutableStateOf(WhatsNewFilter.ALL) }
    val activeFilter = if (filters.isEmpty()) WhatsNewFilter.ALL else selected
    val filtered = remember(noticeable, activeFilter) { noticeable.filter { it.matches(activeFilter) } }
    val days = remember(filtered, zone) { filtered.byDay(zone) }
    val unnoticed = remember(changes, zone) { changes.filterNot { it.noticeable }.byDay(zone).values.flatten() }
    var unnoticedOpen by rememberSaveable { mutableStateOf(false) }
    Column(modifier.fillMaxSize()) {
        BackHeader(stringResource(R.string.whats_new_page), onBack)
        LazyColumn(
            contentPadding = PaddingValues(bottom = 24.dp),
            modifier = Modifier.weight(1f).testTag(WHATS_NEW_LIST_TAG),
        ) {
            if (!page.asking && (page.trouble != null || changes.isEmpty())) {
                item(key = "trouble") { Trouble(page, onTryAgain) }
            }
            if (filters.isNotEmpty()) {
                item(key = "filters") {
                    FilterChips(filters, counts, activeFilter) { selected = it }
                }
            }
            if (activeFilter != WhatsNewFilter.ALL && days.isEmpty()) {
                item(key = "filter-empty") { EmptyFilter { selected = WhatsNewFilter.ALL } }
            }
            days.forEach { (day, those) ->
                item(key = "day $day") { SectionTitle(dayName(day, today)) }
                items(those) { ChangeRow(it, Modifier.padding(horizontal = 16.dp), zone) }
            }
            if (activeFilter == WhatsNewFilter.ALL && unnoticed.isNotEmpty()) {
                item(key = "unnoticed") {
                    Unnoticed(unnoticed.size, unnoticedOpen) { unnoticedOpen = !unnoticedOpen }
                }
                if (unnoticedOpen) items(unnoticed) { ChangeRow(it, Modifier.padding(horizontal = 16.dp), zone) }
            }
        }
    }
}

@Composable
private fun FilterChips(
    filters: List<WhatsNewFilter>,
    counts: Map<WhatsNewFilter, Int>,
    selected: WhatsNewFilter,
    onSelect: (WhatsNewFilter) -> Unit,
) {
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 4.dp)
            .testTag(WHATS_NEW_FILTERS_TAG),
    ) {
        filters.forEach { filter ->
            FilterChip(
                selected = filter == selected,
                onClick = { onSelect(filter) },
                label = { Text(filterLabel(filter, counts[filter] ?: 0)) },
                modifier = Modifier.testTag(whatsNewFilterTag(filter)),
            )
        }
    }
}

@Composable
private fun EmptyFilter(onShowAll: () -> Unit) {
    Column(Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
        Text(
            stringResource(R.string.whats_new_filter_empty),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        TextButton(onClick = onShowAll) { Text(stringResource(R.string.whats_new_show_all)) }
    }
}

@Composable
private fun filterLabel(filter: WhatsNewFilter, count: Int): String = when (filter) {
    WhatsNewFilter.ALL -> stringResource(R.string.whats_new_filter_all, count)
    WhatsNewFilter.FEATURES -> stringResource(R.string.whats_new_filter_features, count)
    WhatsNewFilter.FIXES -> stringResource(R.string.whats_new_filter_fixes, count)
    WhatsNewFilter.IMPROVEMENTS -> stringResource(R.string.whats_new_filter_improvements, count)
    WhatsNewFilter.MAJOR -> stringResource(R.string.whats_new_filter_major, count)
}

@Composable
private fun Trouble(page: WhatsNewPage, onTryAgain: () -> Unit) {
    val nothingKept = page.changes.isNullOrEmpty()
    Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
        Text(
            stringResource(if (nothingKept) R.string.whats_new_none else R.string.whats_new_older),
            style = MaterialTheme.typography.bodyMedium,
        )
        page.trouble?.let {
            Text(
                stringResource(R.string.whats_new_trouble, it),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        TextButton(onClick = onTryAgain) { Text(stringResource(R.string.whats_new_try_again)) }
    }
}

@Composable
private fun Unnoticed(count: Int, open: Boolean, onToggle: () -> Unit) {
    Opener(
        open = open,
        onToggle = onToggle,
        show = R.string.whats_new_show_unnoticed,
        hide = R.string.whats_new_hide_unnoticed,
        modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 16.dp).testTag(WHATS_NEW_UNNOTICED_TAG),
    ) { place ->
        Text(
            pluralStringResource(R.plurals.whats_new_unnoticed, count, count),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = place,
        )
    }
}

@Composable
private fun dayName(day: LocalDate, today: LocalDate): String {
    val locale = LocalConfiguration.current.locales[0]
    val dates = remember(locale) { DateTimeFormatter.ofLocalizedDate(FormatStyle.FULL).withLocale(locale) }
    return when (day) {
        today -> stringResource(R.string.whats_new_today)
        today.minusDays(1) -> stringResource(R.string.whats_new_yesterday)
        else -> stringResource(R.string.whats_new_day, dates.format(day))
    }
}

internal fun whatsNewFilterTag(filter: WhatsNewFilter): String = "whats-new-filter-${filter.name.lowercase()}"

internal const val WHATS_NEW_LIST_TAG = "whats-new-list"
internal const val WHATS_NEW_FILTERS_TAG = "whats-new-filters"
internal const val WHATS_NEW_UNNOTICED_TAG = "whats-new-unnoticed"
