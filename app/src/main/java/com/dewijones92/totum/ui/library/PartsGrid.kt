package com.dewijones92.totum.ui.library

import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.dewijones92.totum.R
import com.dewijones92.totum.parts.TotumPart
import com.dewijones92.totum.parts.homeScreenItems
import com.dewijones92.totum.parts.nameOf

@Composable
internal fun PartsGrid(icons: List<PartIcon>, onOpen: (TotumPart) -> Unit, modifier: Modifier = Modifier) {
    Column(modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 8.dp).testTag(PARTS_GRID_TAG)) {
        Text(
            stringResource(R.string.parts_section),
            style = MaterialTheme.typography.titleLarge,
            modifier = Modifier.padding(horizontal = 8.dp),
        )
        Text(
            stringResource(R.string.parts_section_hint),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 8.dp).padding(bottom = 4.dp),
        )
        BoxWithConstraints {
            val columns = columnsIn(maxWidth, LocalDensity.current.fontScale)
            Column {
                icons.chunked(columns).forEach { row ->
                    Row {
                        row.forEach { PartIconCell(it, onOpen, Modifier.weight(1f)) }
                        repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
                    }
                }
            }
        }
    }
}

internal fun columnsIn(width: Dp, fontScale: Float): Int =
    (width / (CELL_WIDTH * fontScale.coerceAtLeast(1f))).toInt().coerceIn(2, MOST_COLUMNS)

@Composable
private fun PartIconCell(icon: PartIcon, onOpen: (TotumPart) -> Unit, modifier: Modifier = Modifier) {
    val part = icon.part
    PartMenu(part, modifier) { showMenu ->
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(6.dp),
            modifier = Modifier
                .fillMaxWidth()
                .clip(MaterialTheme.shapes.large)
                .combinedClickable(
                    onClick = { onOpen(part) },
                    onLongClickLabel = stringResource(R.string.part_home),
                    onLongClick = showMenu,
                )
                .padding(horizontal = 4.dp, vertical = 10.dp)
                .testTag(partTag(part)),
        ) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier.size(ROUND).clip(CircleShape).background(part.look.colour),
            ) {
                Icon(painterResource(part.look.icon), null, Modifier.size(GLYPH), tint = Color.White)
            }
            Text(
                LocalResources.current.nameOf(part),
                style = MaterialTheme.typography.labelLarge,
                textAlign = TextAlign.Center,
            )
            icon.news?.let {
                Text(
                    it,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                )
            }
        }
    }
}

/** What a long press on a part shows, wherever the part stands in the Library. */
@Composable
internal fun PartMenu(
    part: TotumPart,
    modifier: Modifier = Modifier,
    content: @Composable (showMenu: () -> Unit) -> Unit,
) {
    var open by remember { mutableStateOf(false) }
    Box(modifier) {
        content { open = true }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }, shape = MaterialTheme.shapes.medium) {
            Text(
                stringResource(part.line),
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
            )
            homeScreenItems(part).forEach { item ->
                DropdownMenuItem(
                    text = { Text(item.label) },
                    leadingIcon = { Icon(item.icon, contentDescription = null) },
                    onClick = {
                        open = false
                        item.onClick()
                    },
                    modifier = Modifier.testTag(item.tag),
                )
            }
        }
    }
}

internal fun partTag(part: TotumPart): String = "part-${part.key}"

const val PARTS_GRID_TAG: String = "library-parts"
private val CELL_WIDTH = 88.dp
private const val MOST_COLUMNS = 10
private val ROUND = 56.dp
private val GLYPH = 28.dp
