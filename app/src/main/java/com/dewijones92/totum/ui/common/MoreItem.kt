package com.dewijones92.totum.ui.common

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import com.dewijones92.totum.R
import com.dewijones92.totum.common.Diag

/**
 * Something a screen's title row can do that is not used often enough to have its own icon there.
 *
 * [count] is shown as a badge, here and on the closed menu. [on] is for a switch. [choices] take the menu's place when
 * it is picked. Whatever [onClick] opens has to live outside the menu, which is gone by then.
 */
class MoreItem(
    val label: String,
    val icon: ImageVector,
    val tag: String = "",
    val count: Int = 0,
    val on: Boolean? = null,
    val whyNot: String? = null,
    val choices: List<MoreItem> = emptyList(),
    val description: String = label,
    val onClick: () -> Unit = {},
)

/** The rest of a title row in one menu that says "More" (ADR 312). A single thing gets its own icon instead. */
@Composable
internal fun MoreAction(items: List<MoreItem>) {
    when (items.size) {
        0 -> return
        1 -> MoreItemIcon(items.single())
        else -> MoreMenu(items)
    }
}

@Composable
internal fun MoreItemIcon(item: MoreItem, modifier: Modifier = Modifier) {
    IconButton(onClick = item.onClick, modifier = modifier.testTag(item.tag)) {
        BadgedBox(badge = { CountBadge(item.count) }) { Icon(item.icon, contentDescription = item.description) }
    }
}

@Composable
private fun MoreMenu(items: List<MoreItem>) {
    var open by remember { mutableStateOf(false) }
    var inside by remember { mutableStateOf<String?>(null) }
    val close = {
        open = false
        inside = null
    }
    Box {
        TextButton(
            onClick = { open = true },
            contentPadding = MorePadding,
            modifier = Modifier.testTag(MORE_ACTION_TAG).semantics { role = Role.DropdownList },
        ) {
            BadgedBox(badge = { CountBadge(items.sumOf { it.count }) }) { Text(stringResource(R.string.header_more)) }
        }
        DropdownMenu(expanded = open, onDismissRequest = close, shape = MaterialTheme.shapes.medium) {
            val shown = items.firstOrNull { it.label == inside }?.choices ?: items
            shown.forEach { item ->
                MoreMenuRow(item) {
                    Diag.log("ui", "dewidebug picked in More: ${item.tag.ifEmpty { "a choice of $inside" }}")
                    if (item.choices.isEmpty()) {
                        close()
                        item.onClick()
                    } else {
                        inside = item.label
                    }
                }
            }
        }
    }
}

@Composable
private fun MoreMenuRow(item: MoreItem, onClick: () -> Unit) {
    val state = item.on?.let { stringResource(if (it) R.string.more_item_on else R.string.more_item_off) }
    DropdownMenuItem(
        text = {
            Column {
                Text(item.label)
                item.whyNot?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
            }
        },
        leadingIcon = { Icon(item.icon, contentDescription = null) },
        trailingIcon = {
            if (item.on == true) Icon(Icons.Filled.Check, contentDescription = null) else CountBadge(item.count)
        },
        enabled = item.whyNot == null,
        onClick = onClick,
        modifier = Modifier.testTag(item.tag).semantics { state?.let { stateDescription = it } },
    )
}

@Composable
private fun CountBadge(count: Int) {
    if (count > 0) Badge { Text(count.toString()) }
}

const val MORE_ACTION_TAG = "header-more"
private val MorePadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp)
