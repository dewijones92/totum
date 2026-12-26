package com.dewijones92.totum.ui.common

import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import com.dewijones92.totum.R
import com.dewijones92.totum.common.DeviceWord
import com.dewijones92.totum.domain.DownloadState
import com.dewijones92.totum.domain.HomeFileIds
import com.dewijones92.totum.domain.MediaItem
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.isOnThisPhone

/** Files of another device that cannot be played here, and what to call that device (ADR 296). */
internal val LocalFilesElsewhere =
    staticCompositionLocalOf<State<Map<MediaItemId, String>>> { mutableStateOf(emptyMap()) }

/** Such a file is shown, but not to be tapped. */
private const val ELSEWHERE_ALPHA = 0.5f

@Composable
internal fun fileElsewhere(id: MediaItemId): String? {
    val elsewhere = LocalFilesElsewhere.current
    val word by remember(elsewhere, id) { derivedStateOf { elsewhere.value[id] } }
    return word
}

@Composable
private fun onlyElsewhereLine(word: String): KeptLine = KeptLine(
    stringResource(if (word == DeviceWord.word) R.string.kept_only_on_another else R.string.kept_only_elsewhere, word),
)

internal class SaidKept(val answer: KeptAnswer, val lines: List<KeptLine>)

/** Where [item] is kept, in the words and the answer that every row, card and sheet gives. */
@Composable
internal fun saidKept(item: MediaItem, download: DownloadState, saysOffline: Boolean = false): SaidKept {
    val elsewhere = fileElsewhere(item.id)
    if (elsewhere != null) return SaidKept(KeptAnswer.OTHER_DEVICE, listOf(onlyElsewhereLine(elsewhere)))
    val kept = keptWhereOf(item, download)
    return SaidKept(kept.answer(), kept.lines(LocalResources.current, nothingHere(download), saysOffline))
}

@Composable
internal fun alphaOf(item: MediaItem, otherwise: Float = 1f): Float =
    if (fileElsewhere(item.id) != null) ELSEWHERE_ALPHA else otherwise

/** Whether a tap on the row plays it here. */
@Composable
internal fun playsOnATap(item: MediaItem): Boolean = fileElsewhere(item.id) == null &&
    (item.mediaUrl != null || item.isOnThisPhone || HomeFileIds.kindOf(item.id.value) != null)
