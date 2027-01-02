package com.dewijones92.totum.ui.library

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.DownloadForOffline
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.dewijones92.totum.R
import com.dewijones92.totum.parts.PartPinButton
import com.dewijones92.totum.parts.TotumPart
import com.dewijones92.totum.ui.common.BuildInfoFooter
import com.dewijones92.totum.ui.common.ScreenHeader
import com.dewijones92.totum.ui.common.pinnedSection
import com.dewijones92.totum.ui.common.recentlySection

@Composable
internal fun LibraryHub(
    parts: List<PartIcon>,
    onOpenPart: (TotumPart) -> Unit,
    modifier: Modifier = Modifier,
    downloads: DownloadsSummary = DownloadsSummary(),
    phoneAlbums: PhoneAlbums = PhoneAlbums(),
    groups: LibraryGroups = LibraryGroups(),
    carryOn: LibraryCarryOn = LibraryCarryOn(),
    report: @Composable () -> Unit = {},
    buttons: @Composable () -> Unit = {},
    kidsCorner: @Composable () -> Unit = {},
) {
    Column(modifier = modifier.fillMaxSize()) {
        ScreenHeader(stringResource(R.string.destination_library))
        LazyColumn(modifier = Modifier.weight(1f).testTag(LIBRARY_LIST_TAG)) {
            item(key = "report") { report() }
            carryOnSection(carryOn)
            item { GroupTiles(groups) }
            item { buttons() }
            pinnedSection()
            recentlySection()
            item { DownloadsCard(downloads) { onOpenPart(TotumPart.DOWNLOADS) } }
            item { PartsGrid(parts, onOpenPart) }
            item { kidsCorner() }
            phoneAlbumsSection(phoneAlbums)
        }
        BuildInfoFooter(onOpen = { onOpenPart(TotumPart.WHATS_NEW) })
    }
}

@Composable
internal fun DownloadsCard(downloads: DownloadsSummary, onOpen: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    PartMenu(TotumPart.DOWNLOADS, Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) { showMenu ->
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(16.dp),
            modifier = Modifier
                .fillMaxWidth()
                .clip(MaterialTheme.shapes.large)
                .background(scheme.surfaceContainerHigh)
                .combinedClickable(
                    onClick = onOpen,
                    onLongClickLabel = stringResource(R.string.part_home),
                    onLongClick = showMenu,
                )
                .padding(start = 16.dp, top = 12.dp, bottom = 12.dp, end = 4.dp)
                .testTag(DOWNLOADS_TILE_TAG),
        ) {
            Icon(Icons.Outlined.DownloadForOffline, contentDescription = null, modifier = Modifier.size(28.dp))
            Column(Modifier.weight(1f)) {
                Text(stringResource(R.string.library_downloads), style = MaterialTheme.typography.titleMedium)
                Text(downloads.describe(), style = MaterialTheme.typography.bodyMedium)
            }
            PartPinButton(TotumPart.DOWNLOADS, tint = scheme.onSurface)
        }
    }
}

@Composable
internal fun LibraryTile(
    icon: ImageVector,
    title: String,
    container: Color,
    content: Color,
    onOpen: () -> Unit,
    modifier: Modifier = Modifier,
    detail: String? = null,
) {
    Column(
        verticalArrangement = Arrangement.SpaceBetween,
        modifier = modifier
            .heightIn(min = TILE_HEIGHT)
            .clip(MaterialTheme.shapes.large)
            .background(container)
            .clickable(onClick = onOpen)
            .padding(16.dp),
    ) {
        Icon(icon, contentDescription = null, tint = content, modifier = Modifier.size(28.dp))
        Text(
            text = title,
            style = MaterialTheme.typography.titleMedium,
            color = content,
            modifier = Modifier.padding(top = 12.dp),
        )
        detail?.let {
            Text(
                text = it,
                style = MaterialTheme.typography.bodyMedium,
                color = content,
                modifier = Modifier.padding(top = 4.dp)
            )
        }
    }
}

internal const val LIBRARY_LIST_TAG = "library-list"
internal const val DOWNLOADS_TILE_TAG = "library-downloads-tile"
private val TILE_HEIGHT = 104.dp
