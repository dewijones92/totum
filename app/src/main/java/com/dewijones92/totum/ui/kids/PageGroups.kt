package com.dewijones92.totum.ui.kids

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import com.dewijones92.totum.R

internal enum class PageGroup(val title: Int, val detail: Int?) {
    GOING(R.string.kids_group_going, R.string.kids_group_going_detail),
    STORY(R.string.kids_group_story, R.string.kids_group_story_detail),
    GAMES(R.string.kids_group_games, detail = null),
    WORDS(R.string.kids_group_words, R.string.kids_group_words_detail),
    VISITS(R.string.kids_group_visits, R.string.kids_group_visits_detail),
    AGAIN(R.string.kids_group_again, R.string.kids_group_again_detail),
    CREDITS(R.string.kids_group_credits, R.string.kids_group_credits_detail),
}

internal class OpenGroup(val open: PageGroup?, val onOpen: (PageGroup?) -> Unit)

internal fun LazyListScope.group(
    which: PageGroup,
    groups: OpenGroup,
    detail: @Composable () -> String = { which.detail?.let { stringResource(it) }.orEmpty() },
    content: LazyListScope.() -> Unit,
) {
    val open = groups.open == which
    item(key = "group ${which.name}") { GroupHeader(which, detail(), open) { groups.onOpen(which.takeIf { !open }) } }
    if (open) content()
}

@Composable
private fun GroupHeader(which: PageGroup, detail: String, open: Boolean, onClick: () -> Unit) {
    val state = stringResource(if (open) R.string.kids_group_open else R.string.kids_group_closed)
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .testTag("$KIDS_GROUP_TAG${which.name}")
            .semantics {
                heading()
                stateDescription = state
            }
            .clickable(role = Role.Button, onClick = onClick)
            .heightIn(min = 64.dp)
            .padding(horizontal = 16.dp, vertical = 8.dp),
    ) {
        Column(Modifier.weight(1f)) {
            Text(stringResource(which.title), style = MaterialTheme.typography.titleMedium)
            Text(
                text = detail,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Icon(if (open) Icons.Filled.KeyboardArrowUp else Icons.Filled.KeyboardArrowDown, contentDescription = null)
    }
}

internal const val KIDS_GROUP_TAG = "kids-group-"
