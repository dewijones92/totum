package com.dewijones92.totum.ui.notifications

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.dewijones92.totum.R
import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.domain.MediaKind
import com.dewijones92.totum.domain.searchableText
import com.dewijones92.totum.ui.common.BackHeader
import com.dewijones92.totum.ui.common.FilterToggle
import com.dewijones92.totum.ui.common.FilterableList
import com.dewijones92.totum.ui.common.LoadMoreUnlessFiltered
import com.dewijones92.totum.ui.common.MediaItemRow
import com.dewijones92.totum.ui.common.SelectableMediaList
import com.dewijones92.totum.ui.common.ShapeControl
import com.dewijones92.totum.ui.common.nextPageFooter
import com.dewijones92.totum.ui.common.playStateOf
import com.dewijones92.totum.ui.common.rememberListFilter
import com.dewijones92.totum.ui.common.rememberListShape
import com.dewijones92.totum.ui.common.rememberSelection
import com.dewijones92.totum.ui.common.rowFacts
import com.dewijones92.totum.ui.common.rowTint
import com.dewijones92.totum.ui.common.shapedBy

/**
 * New uploads from your subscriptions since you last looked — the stand-in for
 * YouTube's notification bell. Shows a snapshot of what was new on open, then
 * marks everything seen so the badge clears (the list itself stays put).
 */
@Composable
fun NotificationsScreen(
    viewModel: NotificationsViewModel,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val uploads by viewModel.uploads.collectAsStateWithLifecycle()
    val hasMore by viewModel.hasMore.collectAsStateWithLifecycle()
    val loadingMore by viewModel.loadingMore.collectAsStateWithLifecycle()
    val nextPageFailed by viewModel.nextPageFailed.collectAsStateWithLifecycle()
    LaunchedEffect(Unit) {
        Diag.log(
            "notifications",
            "dewidebug New uploads opened: ${uploads.size} row(s), ${uploads.count { it.unread }} unread, " +
                "${uploads.count { !it.unread }} already seen; more pages follow as the list is scrolled " +
                "(more=$hasMore)",
        )
        viewModel.markAllSeen()
    }

    Surface(modifier = modifier.fillMaxSize()) {
        Column {
            val listFilter = rememberListFilter("notifications")
            val shape = rememberListShape("notifications")
            BackHeader(
                stringResource(R.string.notifications_title),
                onBack,
                subtitle = stringResource(R.string.notifications_subtitle),
            ) {
                ShapeControl(shape)
                FilterToggle(listFilter, uploads.size)
            }
            val selection = rememberSelection("notifications")
            if (uploads.isEmpty()) {
                Text(
                    text = stringResource(R.string.notifications_empty),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(32.dp),
                )
            } else {
                val shaped = uploads.shapedBy(shape) { it.item }
                FilterableList("notifications", shaped, { it.item.searchableText }, filter = listFilter) { shown, _ ->
                    SelectableMediaList("notifications", shaped, shown, { it.item }, hoisted = selection) {
                        val listState = rememberLazyListState()
                        LoadMoreUnlessFiltered(
                            listFilter,
                            listState,
                            enabled = hasMore && !loadingMore,
                            shownCount = shown.size,
                            loadMore = viewModel::loadMore,
                        )
                        LazyColumn(state = listState, modifier = Modifier.fillMaxSize()) {
                            itemsIndexed(shown, key = { _, upload -> upload.item.id.value }) { index, upload ->
                                // One divider between the unread run and the rest, so the boundary is
                                // visible without a header shouting at you.
                                if (index > 0 && !upload.unread && shown[index - 1].unread) {
                                    SeenSince()
                                }
                                MediaItemRow(
                                    item = upload.item,
                                    subtitleLines = rowFacts(upload.item, MediaKind.VIDEO),
                                    pillar = MediaKind.VIDEO,
                                    onPlay = { viewModel.play(upload.item) },
                                    // Through the row's own tint rather than a background of our own:
                                    // two backgrounds composite, and a played unread row wore both.
                                    tint = rowTint(
                                        pillar = MediaKind.VIDEO,
                                        playState = playStateOf(upload.item.id),
                                        unread = upload.unread,
                                    ),
                                )
                            }
                            nextPageFooter(loadingMore, nextPageFailed, viewModel::loadMore)
                        }
                    }
                }
            }
        }
    }
}

/** Marks where the new ones end and the ones you have already seen begin. */
@Composable
private fun SeenSince() {
    Text(
        text = stringResource(R.string.notifications_seen_already),
        style = MaterialTheme.typography.labelMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(start = 16.dp, top = 20.dp, bottom = 4.dp),
    )
}
