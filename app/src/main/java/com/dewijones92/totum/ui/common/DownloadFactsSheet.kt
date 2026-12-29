package com.dewijones92.totum.ui.common

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.dewijones92.totum.R
import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.di.AppContainer
import com.dewijones92.totum.domain.DownloadFacts
import com.dewijones92.totum.domain.MediaItem
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.TransferPlace
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** The facts of every download, provided once at the root. A row reads only its own (ADR 61). */
internal val LocalDownloadFacts =
    staticCompositionLocalOf<State<Map<MediaItemId, DownloadFacts>>> { mutableStateOf(emptyMap()) }

/** The space that is left on the phone and on the Pi, or null where nobody knows. */
internal class DownloadRoom(val onPhone: () -> Long? = { null }, val onPi: () -> Long? = { null })

internal val LocalDownloadRoom = staticCompositionLocalOf { DownloadRoom() }

@Composable
internal fun ProvideDownloadFacts(container: AppContainer, content: @Composable () -> Unit) {
    val facts = remember(container) { container.downloadManager.facts() }.collectAsStateWithLifecycle(emptyMap())
    val room = remember(container) {
        DownloadRoom(container::freeDownloadSpaceBytes) { container.homeDownloads.storage.value?.freeBytes }
    }
    CompositionLocalProvider(LocalDownloadFacts provides facts, LocalDownloadRoom provides room, content = content)
}

@Composable
internal fun downloadFactsOf(id: MediaItemId): DownloadFacts? {
    val facts = LocalDownloadFacts.current
    return remember(facts, id) { derivedStateOf { facts.value[id] } }.value
}

@Composable
internal fun DownloadFactsLine(id: MediaItemId, told: ToldDownload, modifier: Modifier = Modifier) {
    val resources = LocalResources.current
    val text = mainFacts(resources, told).takeIf { it.isNotEmpty() }?.joinToString("\n") ?: return
    val readyAt = remember(id) { ReadyAt() }
    val spoken = spokenFacts(resources, told, readyAt.toSay(System.currentTimeMillis(), told.facts.pace?.secondsLeft))
    Recompositions.count(DOWNLOAD_FACTS_TAG)
    Text(
        text = text,
        style = MaterialTheme.typography.labelMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = modifier.fillMaxWidth().padding(top = 2.dp).testTag("$DOWNLOAD_FACTS_TAG-${id.value}")
            .semantics { contentDescription = spoken ?: text },
    )
}

/** Opens everything that is known about one download. [onFetchAnyway] is there when only a film was to be had. */
@Composable
internal fun DownloadDetailsButton(item: MediaItem, told: ToldDownload, onFetchAnyway: (() -> Unit)? = null) =
    OpensDetails(item, told, onFetchAnyway) { open, modifier ->
        TextButton(onClick = open, modifier = modifier) { Text(stringResource(R.string.download_details)) }
    }

/** The same as an icon, for a row that has no line of buttons. */
@Composable
internal fun DownloadDetailsIcon(item: MediaItem, told: ToldDownload) = OpensDetails(item, told) { open, modifier ->
    IconButton(onClick = open, modifier = modifier) {
        Icon(Icons.Outlined.Info, contentDescription = stringResource(R.string.download_details_spoken))
    }
}

@Composable
private fun OpensDetails(
    item: MediaItem,
    told: ToldDownload,
    onFetchAnyway: (() -> Unit)? = null,
    button: @Composable (open: () -> Unit, modifier: Modifier) -> Unit,
) {
    var isOpen by rememberSaveable(item.id.value) { mutableStateOf(false) }
    val open = {
        Diag.log("download", "the details of ${item.id.value} opened: $told")
        isOpen = true
    }
    button(open, Modifier.testTag("$DOWNLOAD_DETAILS_TAG-${item.id.value}"))
    if (isOpen) DownloadFactsSheet(item, told, onFetchAnyway) { isOpen = false }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DownloadFactsSheet(
    item: MediaItem,
    told: ToldDownload,
    onFetchAnyway: (() -> Unit)?,
    onDismiss: () -> Unit,
) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
    ) {
        DownloadSheetContent(
            item,
            told,
            onFetchAnyway?.let { fetch ->
                {
                    onDismiss()
                    fetch()
                }
            },
        )
    }
}

@Composable
internal fun DownloadSheetContent(item: MediaItem, told: ToldDownload, onFetchAnyway: (() -> Unit)?) = Column(
    verticalArrangement = Arrangement.spacedBy(8.dp),
    modifier = Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).navigationBarsPadding()
        .padding(start = 24.dp, end = 24.dp, bottom = 24.dp).testTag(DOWNLOAD_SHEET_TAG),
) {
    val title = item.face().title
    val lines = factWords(told)
    val all = (listOf(title) + mainFacts(LocalResources.current, told) + lines).joinToString("\n")
    Text(title, style = MaterialTheme.typography.titleMedium)
    DownloadFactsLine(item.id, told)
    lines.forEach { Text(it, style = MaterialTheme.typography.bodyMedium) }
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        onFetchAnyway?.let { Button(onClick = it) { Text(stringResource(R.string.downloads_fetch_anyway)) } }
        TextButton(onClick = rememberCopy(all, stringResource(R.string.download_details_noun))) {
            Text(stringResource(R.string.crash_copy))
        }
    }
}

/** The file a finished download is: its codecs, bitrate and container, or null when nobody told them. */
@Composable
internal fun fileLineOf(told: ToldDownload?): String? = told?.fileLine()?.text(LocalResources.current)

/** The lines below the main ones, for the details in an item's menu. */
@Composable
internal fun DownloadFactLines(told: ToldDownload, modifier: Modifier = Modifier) = factWords(told).forEach { line ->
    Text(line, style = MaterialTheme.typography.bodyMedium, modifier = modifier)
}

@Composable
private fun factWords(told: ToldDownload): List<String> {
    val resources = LocalResources.current
    val room = LocalDownloadRoom.current
    val free by produceState<Long?>(null, room, told.place) {
        value = withContext(Dispatchers.IO) { if (told.place == TransferPlace.PI) room.onPi() else room.onPhone() }
    }
    return told.lines(free).map { it.text(resources) }
}

internal const val DOWNLOAD_FACTS_TAG = "download-facts"
internal const val DOWNLOAD_DETAILS_TAG = "download-details"
internal const val DOWNLOAD_SHEET_TAG = "download-sheet"
