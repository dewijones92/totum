package com.dewijones92.totum.browser.app

import androidx.annotation.StringRes
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.dewijones92.totum.browser.Tab
import com.dewijones92.totum.browser.TabKind

@Composable
internal fun TabsScreen(shelf: TabShelf, onLeave: () -> Unit) {
    val leaveAfter = { act: () -> Unit ->
        act()
        onLeave()
    }
    Column(Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(stringResource(R.string.tabs_title), style = MaterialTheme.typography.headlineSmall)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Act(R.string.tabs_new) { leaveAfter { shelf.newTab(TabKind.ORDINARY) } }
            Act(R.string.tabs_new_private) { leaveAfter { shelf.newTab(TabKind.PRIVATE) } }
            if (shelf.hasPrivateTabs) Act(R.string.tabs_close_private) { shelf.closeAll(TabKind.PRIVATE) }
            Act(R.string.tabs_back, onLeave)
        }
        LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            items(shelf.tabs.all, key = { it.id.number }) { tab ->
                TabRow(
                    tab = tab,
                    isChosen = tab.id == shelf.tabs.chosen,
                    onChoose = { leaveAfter { shelf.choose(tab.id) } },
                    onClose = { shelf.close(tab.id) },
                )
            }
        }
    }
}

@Composable
private fun Act(@StringRes says: Int, onClick: () -> Unit) {
    Button(onClick = onClick) { Text(stringResource(says)) }
}

@Composable
private fun TabRow(tab: Tab, isChosen: Boolean, onChoose: () -> Unit, onClose: () -> Unit) {
    val isPrivate = tab.kind == TabKind.PRIVATE
    val empty = stringResource(if (isPrivate) R.string.tabs_empty_private else R.string.tabs_empty)
    val closes = stringResource(R.string.tabs_close)
    val colors = MaterialTheme.colorScheme
    Surface(
        shape = MaterialTheme.shapes.medium,
        color = if (isChosen) colors.primaryContainer else colors.surfaceContainerHigh,
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f).clickable(onClick = onChoose).padding(16.dp)) {
                val name = tab.title.ifBlank { tab.address?.site ?: empty }
                Text(if (isPrivate && tab.address != null) "${stringResource(R.string.bar_private)} $name" else name)
                tab.address?.let { Text(it.site, style = MaterialTheme.typography.bodySmall) }
            }
            TextButton(
                onClick = onClose,
                modifier = Modifier.semantics { contentDescription = closes },
            ) { Text("✖️") }
        }
    }
}
