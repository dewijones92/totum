package com.dewijones92.totum.ui.player

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.dewijones92.totum.R
import com.dewijones92.totum.innertube.comments.Comment
import com.dewijones92.totum.ui.common.MediaThumbnail
import com.dewijones92.totum.ui.common.rememberCopier
import com.dewijones92.totum.ui.common.rememberLinkOpener
import com.dewijones92.totum.ui.common.withLinks

@Composable
internal fun CommentBody(
    comment: Comment,
    onSeekTo: (SeekAsk) -> Unit,
    isReply: Boolean = false,
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        if (comment.isPinned) {
            CommentPinnedBanner(comment.id)
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.Top,
        ) {
            MediaThumbnail(
                url = comment.authorAvatarUrl,
                contentDescription = null,
                shape = CircleShape,
                modifier = Modifier
                    .padding(top = 2.dp)
                    .size(if (isReply) REPLY_AVATAR_SIZE else COMMENT_AVATAR_SIZE),
            )
            Column(modifier = Modifier.weight(1f)) {
                CommentHeader(comment)
                CommentText(comment, onSeekTo)
                CommentFooter(comment)
            }
        }
    }
}

@Composable
private fun CommentPinnedBanner(commentId: String) {
    Text(
        text = stringResource(R.string.comments_pinned),
        style = MaterialTheme.typography.labelMedium,
        color = MaterialTheme.colorScheme.secondary,
        modifier = Modifier
            .padding(bottom = 4.dp)
            .testTag(COMMENT_PINNED_TAG + commentId),
    )
}

@Composable
private fun CommentHeader(comment: Comment) {
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
        itemVerticalAlignment = Alignment.CenterVertically,
    ) {
        CommentAuthorBadge(comment)
        if (comment.isVerified) {
            Icon(
                imageVector = Icons.Filled.CheckCircle,
                contentDescription = stringResource(R.string.comments_verified),
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(14.dp),
            )
        }
        comment.publishedTime?.let { published ->
            Text(
                text = published,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        if (comment.isEdited) {
            Text(
                text = stringResource(R.string.comments_edited),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.testTag(COMMENT_EDITED_TAG + comment.id),
            )
        }
    }
}

@Composable
private fun CommentAuthorBadge(comment: Comment) {
    if (comment.isCreator) {
        Surface(
            color = MaterialTheme.colorScheme.primaryContainer,
            shape = RoundedCornerShape(10.dp),
            modifier = Modifier.testTag(COMMENT_CREATOR_TAG + comment.id),
        ) {
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                itemVerticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
            ) {
                Text(
                    text = comment.author,
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                )
                Text(
                    text = stringResource(R.string.comments_creator),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                )
            }
        }
    } else {
        Text(
            text = comment.author,
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onSurface,
        )
    }
}

@Composable
private fun CommentText(comment: Comment, onSeekTo: (SeekAsk) -> Unit) {
    var expanded by rememberSaveable(comment.id) { mutableStateOf(false) }
    var overflows by remember(comment.id, comment.text) { mutableStateOf(false) }
    val linkColor = MaterialTheme.colorScheme.primary
    val open by rememberUpdatedState(rememberLinkOpener())
    val seek by rememberUpdatedState(onSeekTo)
    val annotated = remember(comment.text, linkColor) {
        comment.text.withLinks(linkColor, { open(it) }) { ms ->
            seek(SeekAsk(SeekSource.COMMENT_TIME_LINK, ms, "a time in a comment tapped"))
        }
    }
    Text(
        text = annotated,
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurface,
        maxLines = if (expanded) Int.MAX_VALUE else COMMENT_COLLAPSED_LINES,
        overflow = TextOverflow.Clip,
        onTextLayout = { layout ->
            if (!expanded && layout.hasVisualOverflow) overflows = true
        },
        modifier = Modifier
            .padding(top = 4.dp)
            .testTag(COMMENT_BODY_TAG + comment.id),
    )
    if (overflows || expanded) {
        Text(
            text = stringResource(if (expanded) R.string.show_less else R.string.show_more),
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier
                .padding(top = 4.dp)
                .clickable { expanded = !expanded }
                .testTag(COMMENT_EXPAND_TAG + comment.id),
        )
    }
}

@Composable
private fun CommentFooter(comment: Comment) {
    val copier = rememberCopier()
    val copyWhat = stringResource(R.string.comments_copy_what)
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
        itemVerticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.padding(top = 6.dp),
    ) {
        comment.likeCount?.let { likes ->
            Text(
                text = "👍 $likes",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        if (comment.isHearted) {
            Surface(
                color = MaterialTheme.colorScheme.errorContainer,
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier.testTag(COMMENT_HEARTED_TAG + comment.id),
            ) {
                Text(
                    text = stringResource(R.string.comments_hearted),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onErrorContainer,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                )
            }
        }
        IconButton(
            onClick = { copier(comment.text, copyWhat) },
            modifier = Modifier
                .size(COPY_BUTTON_SIZE)
                .testTag(COMMENT_COPY_TAG + comment.id),
        ) {
            Icon(
                imageVector = Icons.Filled.ContentCopy,
                contentDescription = stringResource(R.string.copy_what, copyWhat),
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(16.dp),
            )
        }
    }
}

private val COMMENT_AVATAR_SIZE = 32.dp
private val REPLY_AVATAR_SIZE = 24.dp
private val COPY_BUTTON_SIZE = 32.dp
private const val COMMENT_COLLAPSED_LINES = 5

internal const val COMMENT_PINNED_TAG = "comment-pinned:"
internal const val COMMENT_CREATOR_TAG = "comment-creator:"
internal const val COMMENT_HEARTED_TAG = "comment-hearted:"
internal const val COMMENT_EDITED_TAG = "comment-edited:"
internal const val COMMENT_BODY_TAG = "comment-body:"
internal const val COMMENT_EXPAND_TAG = "comment-expand:"
internal const val COMMENT_COPY_TAG = "comment-copy:"
