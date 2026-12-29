package com.dewijones92.totum.ui.cast

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.dewijones92.totum.R
import com.dewijones92.totum.playback.cast.discovery.DiscoveredDevice
import com.dewijones92.totum.playback.cast.tv.StayChoice

/** For a TV that was paired before this was asked. Leaving it is "not now", and what was chosen still plays. */
@Composable
internal fun WhoseTvDialog(device: DiscoveredDevice, onAnswer: (StayChoice?) -> Unit) = AlertDialog(
    onDismissRequest = { onAnswer(null) },
    modifier = Modifier.testTag(WHOSE_TV_DIALOG_TAG),
    title = { Text(stringResource(R.string.whose_tv_title, device.name)) },
    text = {
        Column(
            modifier = Modifier.verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(stringResource(R.string.whose_tv_once))
            WhoseTvAnswers(enabled = true, onAnswer = onAnswer)
        }
    },
    confirmButton = {},
    dismissButton = {
        TextButton(onClick = { onAnswer(null) }, modifier = Modifier.testTag(WHOSE_TV_LATER_TAG)) {
            Text(stringResource(R.string.whose_tv_later))
        }
    },
)

/** Both look the same, so neither is chosen beforehand. */
@Composable
internal fun WhoseTvAnswers(enabled: Boolean, onAnswer: (StayChoice) -> Unit) =
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        StayChoice.entries.forEach { choice ->
            FilledTonalButton(
                onClick = { onAnswer(choice) },
                enabled = enabled,
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier.fillMaxWidth().testTag(WHOSE_TV_ANSWER_PREFIX + choice.name.lowercase()),
            ) {
                Column(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
                    Text(stringResource(choice.words), style = MaterialTheme.typography.titleMedium)
                    Text(stringResource(choice.meaning), style = MaterialTheme.typography.bodySmall)
                }
            }
        }
    }

private val StayChoice.words: Int
    get() = when (this) {
        StayChoice.MINE -> R.string.whose_tv_mine
        StayChoice.VISIT -> R.string.whose_tv_visit
    }

private val StayChoice.meaning: Int
    get() = when (this) {
        StayChoice.MINE -> R.string.whose_tv_mine_means
        StayChoice.VISIT -> R.string.whose_tv_visit_means
    }

const val WHOSE_TV_DIALOG_TAG: String = "whose-tv-dialog"
const val WHOSE_TV_ANSWER_PREFIX: String = "whose-tv-"
const val WHOSE_TV_LATER_TAG: String = "whose-tv-later"
