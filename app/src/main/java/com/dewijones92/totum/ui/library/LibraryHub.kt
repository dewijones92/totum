package com.dewijones92.totum.ui.library

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.PlaylistPlay
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.outlined.AccountCircle
import androidx.compose.material.icons.outlined.Alarm
import androidx.compose.material.icons.outlined.BarChart
import androidx.compose.material.icons.outlined.DownloadForOffline
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Subscriptions
import androidx.compose.material.icons.outlined.Timer
import androidx.compose.material.icons.outlined.VideoLibrary
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.dewijones92.totum.R
import com.dewijones92.totum.ui.common.BuildInfoFooter
import com.dewijones92.totum.ui.common.ScreenHeader
import com.dewijones92.totum.ui.common.pinnedSection
import com.dewijones92.totum.ui.common.recentlySection

@Composable
internal fun LibraryHub(
    onOpenPlaylists: () -> Unit,
    onOpenHistory: () -> Unit,
    onOpenSubscriptions: () -> Unit,
    onOpenAccount: () -> Unit,
    onOpenStats: () -> Unit,
    onOpenDownloads: () -> Unit,
    modifier: Modifier = Modifier,
    onOpenStarred: () -> Unit = {},
    downloads: DownloadsSummary = DownloadsSummary(),
    phoneAlbums: PhoneAlbums = PhoneAlbums(),
    alarms: LibraryAlarms = LibraryAlarms(),
    clock: LibraryClock = LibraryClock(),
    groups: LibraryGroups = LibraryGroups(),
    carryOn: LibraryCarryOn = LibraryCarryOn(),
    jellyfin: LibraryJellyfin = LibraryJellyfin(),
    report: @Composable () -> Unit = {},
    kidTv: @Composable () -> Unit = {},
    kidsCorner: @Composable () -> Unit = {},
) {
    Column(modifier = modifier.fillMaxSize()) {
        ScreenHeader(stringResource(R.string.destination_library))
        LazyColumn(modifier = Modifier.weight(1f).testTag(LIBRARY_LIST_TAG)) {
            item(key = "report") { report() }
            carryOnSection(carryOn)
            item { GroupTiles(groups) }
            item { kidTv() }
            pinnedSection()
            recentlySection()
            item {
                LibraryTiles(
                    onOpenPlaylists,
                    onOpenSubscriptions,
                    onOpenHistory,
                    onOpenAccount,
                    onOpenStats,
                    onOpenDownloads,
                    onOpenStarred,
                    downloads,
                    alarms,
                    clock,
                    jellyfin,
                )
            }
            item { kidsCorner() }
            phoneAlbumsSection(phoneAlbums)
        }
        BuildInfoFooter()
    }
}

@Composable
private fun LibraryTiles(
    onOpenPlaylists: () -> Unit,
    onOpenSubscriptions: () -> Unit,
    onOpenHistory: () -> Unit,
    onOpenAccount: () -> Unit,
    onOpenStats: () -> Unit,
    onOpenDownloads: () -> Unit,
    onOpenStarred: () -> Unit,
    downloads: DownloadsSummary,
    alarms: LibraryAlarms,
    clock: LibraryClock,
    jellyfin: LibraryJellyfin,
) {
    val scheme = MaterialTheme.colorScheme
    Column(
        verticalArrangement = Arrangement.spacedBy(TILE_GAP),
        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(TILE_GAP)) {
            LibraryTile(
                Icons.Outlined.BarChart,
                stringResource(R.string.stats_tile),
                scheme.tertiary,
                scheme.onTertiary,
                onOpenStats,
                Modifier.weight(1f),
            )
            LibraryTile(
                Icons.Filled.Star,
                stringResource(R.string.library_starred),
                scheme.primary,
                scheme.onPrimary,
                onOpenStarred,
                Modifier.weight(1f).testTag(STARRED_TILE_TAG),
            )
        }
        Row(horizontalArrangement = Arrangement.spacedBy(TILE_GAP), modifier = Modifier.height(IntrinsicSize.Max)) {
            LibraryTile(
                Icons.Outlined.DownloadForOffline,
                stringResource(R.string.library_downloads),
                scheme.surfaceContainerHigh,
                scheme.onSurface,
                onOpenDownloads,
                Modifier.weight(1f).fillMaxHeight().testTag(DOWNLOADS_TILE_TAG),
                detail = downloads.describe(),
            )
            LibraryTile(
                Icons.Outlined.Alarm,
                stringResource(R.string.alarms_tile),
                scheme.secondaryContainer,
                scheme.onSecondaryContainer,
                alarms.onOpen,
                Modifier.weight(1f).fillMaxHeight().testTag(ALARMS_TILE_TAG),
                detail = alarms.detail,
            )
        }
        LibraryTile(
            Icons.Outlined.Timer,
            stringResource(R.string.clock_name),
            scheme.primaryContainer,
            scheme.onPrimaryContainer,
            clock.onOpen,
            Modifier.fillMaxWidth().testTag(CLOCK_TILE_TAG),
            detail = clock.detail ?: stringResource(R.string.clock_tile_detail),
        )
        jellyfin.onOpen?.let { open ->
            LibraryTile(
                Icons.Outlined.VideoLibrary,
                stringResource(R.string.library_jellyfin),
                scheme.tertiaryContainer,
                scheme.onTertiaryContainer,
                open,
                Modifier.fillMaxWidth().testTag(JELLYFIN_TILE_TAG),
                detail = stringResource(R.string.library_jellyfin_detail),
            )
        }
        CollectionRows(onOpenPlaylists, onOpenSubscriptions, onOpenHistory, onOpenAccount)
    }
}

@Composable
private fun CollectionRows(
    onOpenPlaylists: () -> Unit,
    onOpenSubscriptions: () -> Unit,
    onOpenHistory: () -> Unit,
    onOpenAccount: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    Column(verticalArrangement = Arrangement.spacedBy(TILE_GAP)) {
        Row(horizontalArrangement = Arrangement.spacedBy(TILE_GAP)) {
            LibraryTile(
                Icons.AutoMirrored.Filled.PlaylistPlay,
                stringResource(R.string.playlists_title),
                scheme.secondaryContainer,
                scheme.onSecondaryContainer,
                onOpenPlaylists,
                Modifier.weight(1f),
            )
            LibraryTile(
                Icons.Outlined.Subscriptions,
                stringResource(R.string.all_subscriptions_title),
                scheme.primaryContainer,
                scheme.onPrimaryContainer,
                onOpenSubscriptions,
                Modifier.weight(1f),
            )
        }
        Row(horizontalArrangement = Arrangement.spacedBy(TILE_GAP)) {
            LibraryTile(
                Icons.Outlined.History,
                stringResource(R.string.history_title),
                scheme.tertiaryContainer,
                scheme.onTertiaryContainer,
                onOpenHistory,
                Modifier.weight(1f),
            )
            // Account lives here rather than on the bottom bar: it's visited once to sign in,
            // so it doesn't earn a permanent tab (the queue does).
            LibraryTile(
                Icons.Outlined.AccountCircle,
                stringResource(R.string.destination_account),
                scheme.surfaceContainerHighest,
                scheme.onSurface,
                onOpenAccount,
                Modifier.weight(1f),
            )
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
private val TILE_GAP = 12.dp
private val TILE_HEIGHT = 104.dp

const val STARRED_TILE_TAG: String = "library-starred"

data class LibraryAlarms(val detail: String? = null, val onOpen: () -> Unit = {})

data class LibraryClock(val detail: String? = null, val onOpen: () -> Unit = {})

data class LibraryJellyfin(val onOpen: (() -> Unit)? = null)

const val JELLYFIN_TILE_TAG = "library-jellyfin-tile"

const val CLOCK_TILE_TAG = "library-clock-tile"

const val ALARMS_TILE_TAG = "library-alarms-tile"
