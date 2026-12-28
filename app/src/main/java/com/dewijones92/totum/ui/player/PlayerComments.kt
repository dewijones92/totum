package com.dewijones92.totum.ui.player

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.dewijones92.totum.R
import com.dewijones92.totum.innertube.comments.Comment
import com.dewijones92.totum.innertube.comments.CommentSort
import com.dewijones92.totum.ui.player.WatchViewModel.CommentsState
import com.dewijones92.totum.ui.player.WatchViewModel.PostState
import com.dewijones92.totum.ui.player.WatchViewModel.RepliesState

@Composable
internal fun CommentsSection(
    comments: CommentsState,
    watchActions: WatchActions,
    replies: CommentReplies,
    onSeekTo: (SeekAsk) -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val totalCount = (comments as? CommentsState.Loaded)?.totalCountText
    Column(modifier = modifier.fillMaxWidth()) {
        CommentsHeader(totalCount)
        if (comments is CommentsState.Loaded && comments.availableSorts.size > 1) {
            CommentSortChips(
                selected = comments.sort,
                onSelect = replies.onSelectSort,
            )
        }
        if (watchActions.canAct) {
            CommentComposer(watchActions)
        }
        when (comments) {
            CommentsState.Loading -> CommentsLoadingRow(stringResource(R.string.comments_loading))
            CommentsState.Disabled -> PlayerNote(stringResource(R.string.comments_disabled))
            CommentsState.Error -> CommentsErrorBlock(
                message = stringResource(R.string.comments_error),
                onRetry = replies.onRetry,
                retryTag = COMMENT_RETRY_TAG,
            )
            is CommentsState.Loaded -> CommentsLoadedContent(comments, replies, onSeekTo)
        }
    }
}

@Composable
private fun CommentsHeader(totalCount: String?) {
    val title = stringResource(R.string.comments_title)
    val heading = if (totalCount != null) {
        stringResource(R.string.comments_title_with_count, title, totalCount)
    } else {
        title
    }
    Text(
        text = heading,
        style = MaterialTheme.typography.titleLarge,
        modifier = Modifier.padding(bottom = 10.dp),
    )
}

@Composable
private fun CommentSortChips(
    selected: CommentSort,
    onSelect: (CommentSort) -> Unit,
) {
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
        modifier = Modifier.padding(bottom = 12.dp),
    ) {
        FilterChip(
            selected = selected == CommentSort.TOP,
            onClick = { onSelect(CommentSort.TOP) },
            label = { Text(stringResource(R.string.comments_sort_top)) },
            modifier = Modifier.testTag(COMMENT_SORT_TOP_TAG),
        )
        FilterChip(
            selected = selected == CommentSort.NEWEST,
            onClick = { onSelect(CommentSort.NEWEST) },
            label = { Text(stringResource(R.string.comments_sort_newest)) },
            modifier = Modifier.testTag(COMMENT_SORT_NEWEST_TAG),
        )
    }
}

@Composable
private fun CommentComposer(watchActions: WatchActions) {
    var text by remember { mutableStateOf("") }
    LaunchedEffect(watchActions.postState) {
        if (watchActions.postState == PostState.Posted) {
            text = ""
            watchActions.onPostHandled()
        }
    }
    Column(modifier = Modifier.padding(bottom = 20.dp)) {
        OutlinedTextField(
            value = text,
            onValueChange = { text = it },
            placeholder = { Text(stringResource(R.string.comment_hint)) },
            modifier = Modifier.fillMaxWidth(),
            enabled = watchActions.postState != PostState.Posting,
        )
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 4.dp),
            horizontalArrangement = Arrangement.End,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (watchActions.postState == PostState.Failed) {
                Text(
                    text = stringResource(R.string.comment_failed),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.padding(end = 12.dp),
                )
            }
            TextButton(
                onClick = { watchActions.onPostComment(text) },
                enabled = text.isNotBlank() && watchActions.postState != PostState.Posting,
            ) { Text(stringResource(R.string.comment_post)) }
        }
    }
}

@Composable
private fun CommentsLoadedContent(
    state: CommentsState.Loaded,
    replies: CommentReplies,
    onSeekTo: (SeekAsk) -> Unit,
) {
    when {
        state.switchingSort -> CommentsLoadingRow(stringResource(R.string.comments_loading))
        state.sortError -> CommentsErrorBlock(
            message = stringResource(R.string.comments_error),
            onRetry = replies.onRetry,
            retryTag = COMMENT_RETRY_TAG,
        )
        state.comments.isEmpty() && state.moreToken == null -> PlayerNote(stringResource(R.string.comments_empty))
        else -> {
            state.comments.forEachIndexed { index, comment ->
                CommentRow(comment, replies, onSeekTo)
                if (index < state.comments.lastIndex) {
                    HorizontalDivider(
                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = DIVIDER_ALPHA),
                        modifier = Modifier.padding(bottom = 14.dp),
                    )
                }
            }
            CommentsLoadMoreFooter(state, replies.onLoadMoreComments)
        }
    }
}

@Composable
private fun CommentsLoadMoreFooter(
    state: CommentsState.Loaded,
    onLoadMore: () -> Unit,
) {
    when {
        state.loadingMore -> CommentsLoadingRow(stringResource(R.string.comments_loading_more))
        state.loadMoreError -> CommentsErrorBlock(
            message = stringResource(R.string.comments_load_more_error),
            onRetry = onLoadMore,
            retryTag = COMMENT_LOAD_MORE_TAG,
        )
        state.moreToken != null -> {
            FilledTonalButton(
                onClick = onLoadMore,
                modifier = Modifier
                    .padding(top = 4.dp)
                    .testTag(COMMENT_LOAD_MORE_TAG),
            ) {
                Text(stringResource(R.string.comments_show_more))
            }
        }
    }
}

@Composable
private fun CommentsLoadingRow(label: String) {
    Row(
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.padding(vertical = 8.dp),
    ) {
        CircularProgressIndicator(
            strokeWidth = 2.dp,
            modifier = Modifier.size(18.dp),
        )
        PlayerNote(label)
    }
}

@Composable
private fun CommentsErrorBlock(
    message: String,
    onRetry: () -> Unit,
    retryTag: String,
) {
    Column(
        verticalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier.padding(vertical = 8.dp),
    ) {
        PlayerNote(message)
        FilledTonalButton(
            onClick = onRetry,
            modifier = Modifier.testTag(retryTag),
        ) {
            Text(stringResource(R.string.list_retry))
        }
    }
}

@Composable
private fun CommentRow(
    comment: Comment,
    replies: CommentReplies,
    onSeekTo: (SeekAsk) -> Unit,
) {
    Column(modifier = Modifier.padding(bottom = 14.dp)) {
        CommentBody(comment, onSeekTo)
        if (comment.replyToken != null) {
            val expanded = replies.threads.containsKey(comment.id)
            RepliesToggleButton(
                comment = comment,
                expanded = expanded,
                onClick = { replies.onToggle(comment) },
            )
            if (expanded) {
                RepliesBlock(
                    comment = comment,
                    state = replies.threads[comment.id],
                    onLoadMore = replies.onLoadMore,
                    onRetry = { replies.onRetryReplies(comment) },
                    onSeekTo = onSeekTo,
                )
            }
        }
    }
}

@Composable
private fun RepliesToggleButton(
    comment: Comment,
    expanded: Boolean,
    onClick: () -> Unit,
) {
    val label = if (expanded) stringResource(R.string.replies_hide) else replyCountLabel(comment)
    Surface(
        color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = REPLY_PILL_ALPHA),
        shape = RoundedCornerShape(14.dp),
        modifier = Modifier
            .padding(start = 42.dp, top = 6.dp)
            .clip(RoundedCornerShape(14.dp))
            .clickable(onClick = onClick)
            .testTag(COMMENT_REPLIES_TOGGLE_TAG + comment.id),
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSecondaryContainer,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp),
        )
    }
}

@Composable
private fun replyCountLabel(comment: Comment): String {
    val countText = comment.replyCountText
    return when {
        comment.replyCount > 0 -> pluralStringResource(
            R.plurals.comments_replies_count,
            comment.replyCount,
            comment.replyCount,
        )
        countText != null -> stringResource(R.string.comments_replies_many, countText)
        else -> stringResource(R.string.comments_replies_view)
    }
}

@Composable
private fun RepliesBlock(
    comment: Comment,
    state: RepliesState?,
    onLoadMore: (String) -> Unit,
    onRetry: () -> Unit,
    onSeekTo: (SeekAsk) -> Unit,
) {
    val lineColor = MaterialTheme.colorScheme.outlineVariant
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 18.dp, top = 10.dp)
            .drawBehind {
                val stroke = 2.dp.toPx()
                drawLine(
                    color = lineColor,
                    start = Offset(stroke / 2f, 0f),
                    end = Offset(stroke / 2f, size.height),
                    strokeWidth = stroke,
                    cap = StrokeCap.Round,
                )
            }
            .padding(start = 14.dp),
    ) {
        when (state) {
            null, RepliesState.Loading -> CommentsLoadingRow(stringResource(R.string.replies_loading))
            RepliesState.Error -> CommentsErrorBlock(
                message = stringResource(R.string.replies_error),
                onRetry = onRetry,
                retryTag = COMMENT_REPLIES_RETRY_TAG + comment.id,
            )
            is RepliesState.Loaded -> {
                state.replies.forEach { reply ->
                    Column(modifier = Modifier.padding(bottom = 12.dp)) {
                        CommentBody(reply, onSeekTo, isReply = true)
                    }
                }
                when {
                    state.loadingMore -> CommentsLoadingRow(stringResource(R.string.replies_loading_more))
                    state.loadMoreError -> CommentsErrorBlock(
                        message = stringResource(R.string.replies_load_more_error),
                        onRetry = { onLoadMore(comment.id) },
                        retryTag = COMMENT_REPLIES_MORE_TAG + comment.id,
                    )
                    state.moreToken != null -> {
                        TextButton(
                            onClick = { onLoadMore(comment.id) },
                            modifier = Modifier.testTag(COMMENT_REPLIES_MORE_TAG + comment.id),
                        ) {
                            Text(stringResource(R.string.replies_show_more))
                        }
                    }
                }
            }
        }
    }
}

private const val DIVIDER_ALPHA = 0.5f
private const val REPLY_PILL_ALPHA = 0.7f

internal const val COMMENT_SORT_TOP_TAG = "comments-sort-top"
internal const val COMMENT_SORT_NEWEST_TAG = "comments-sort-newest"
internal const val COMMENT_LOAD_MORE_TAG = "comments-load-more"
internal const val COMMENT_RETRY_TAG = "comments-retry"
internal const val COMMENT_REPLIES_TOGGLE_TAG = "comment-replies-toggle:"
internal const val COMMENT_REPLIES_MORE_TAG = "comment-replies-more:"
internal const val COMMENT_REPLIES_RETRY_TAG = "comment-replies-retry:"
