package com.dewijones92.totum.ui.common

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.dewijones92.totum.R
import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.domain.MediaItem
import com.dewijones92.totum.domain.QualityLabel
import com.dewijones92.totum.domain.pictureHeightName
import com.dewijones92.totum.domain.pillar
import com.dewijones92.totum.domain.titleOf
import com.dewijones92.totum.downloads.DownloadChooser
import com.dewijones92.totum.settings.DownloadChoice
import com.dewijones92.totum.settings.DownloadPlace
import com.dewijones92.totum.video.PictureLimit

const val DOWNLOAD_CHOICE_TAG = "download-choice"

@Composable
internal fun DownloadChoiceAsk(chooser: DownloadChooser) {
    var waiting by remember { mutableStateOf(emptyList<DownloadChooser.Ask>()) }
    var remember by remember { mutableStateOf(false) }
    LaunchedEffect(chooser) { chooser.asks.collect { if (it !in waiting) waiting = waiting + it } }
    val ask = waiting.firstOrNull() ?: return
    val next = { waiting = waiting.drop(1) }
    var place by remember(ask) { mutableStateOf(ask.suggestedPlace) }
    val known = remember(ask) { DownloadChoice.heights.associateWith { chooser.qualityFor(ask.item, it) } }
    val pick = { choice: DownloadChoice? ->
        next()
        chooser.choose(ask, choice, place, remember)
    }
    AlertDialog(
        onDismissRequest = {
            Diag.log("download", "\"${ask.item.title}\": the download question was dismissed; nothing fetched")
            next()
        },
        modifier = Modifier.testTag(DOWNLOAD_CHOICE_TAG),
        title = { Text(stringResource(R.string.download_choice_title, LocalItemShield.current.titleOf(ask.item))) },
        text = {
            Column {
                if (ask.askWhere) PlaceChips(place) { place = it }
                val tooMuch = ask.limit?.takeIf { place == DownloadPlace.PHONE }
                if (tooMuch != null) BeyondThisDevice(tooMuch)
                if (!ask.askWhat) {
                    val go = if (tooMuch != null) R.string.download_choice_go_anyway else R.string.download_choice_go
                    TextButton(onClick = { pick(null) }, modifier = Modifier.fillMaxWidth()) {
                        Text(stringResource(go), modifier = Modifier.fillMaxWidth())
                    }
                }
                if (ask.askWhat && !ask.videoOnly) {
                    TextButton(onClick = { pick(DownloadChoice.Sound) }, modifier = Modifier.fillMaxWidth()) {
                        Text(stringResource(R.string.download_choice_sound), modifier = Modifier.fillMaxWidth())
                    }
                }
                if (ask.askWhat) {
                    DownloadChoice.heights.forEach { height ->
                        TextButton(
                            onClick = { pick(DownloadChoice.Video(height)) },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(videoChoiceText(height, known[height]), modifier = Modifier.fillMaxWidth())
                        }
                    }
                }
                if (ask.askWhat || ask.askWhere) {
                    LabelledCheckbox(remember, stringResource(R.string.download_choice_remember)) { remember = it }
                }
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = next) { Text(stringResource(R.string.cancel)) } },
    )
}

@Composable
private fun BeyondThisDevice(limit: PictureLimit) {
    Text(
        LocalContext.current.warningWords(limit),
        modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
        color = MaterialTheme.colorScheme.error,
    )
}

@Composable
internal fun videoChoiceText(height: Int?, known: QualityLabel?): String = when {
    known != null && height != null -> stringResource(R.string.download_choice_video_label, known.text)
    known != null -> stringResource(R.string.download_choice_video_best_label, known.text)
    height != null -> stringResource(R.string.download_choice_video_label, pictureHeightName(height))
    else -> stringResource(R.string.download_choice_video_best)
}

@Composable
internal fun rememberChooseDownload(): (MediaItem) -> Unit {
    val actions = LocalItemActions.current
    return remember(actions) {
        {
                item: MediaItem ->
            actions?.chooseDownload(item, item.pillar, askAnyway = false)
                ?: Diag.warn("download", "\"${item.title}\": no item actions here; nothing downloaded")
        }
    }
}
