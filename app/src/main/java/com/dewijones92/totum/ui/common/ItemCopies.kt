package com.dewijones92.totum.ui.common

import androidx.compose.foundation.layout.Column
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import com.dewijones92.totum.data.home.HomeJob
import com.dewijones92.totum.domain.DownloadState
import com.dewijones92.totum.ui.player.CopyPlace
import com.dewijones92.totum.ui.player.itemCopies
import com.dewijones92.totum.ui.player.rowText
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

@Composable
internal fun rememberCopyBytes(download: DownloadState): Long? {
    val path = (download as? DownloadState.Downloaded)?.localPath
    val bytes by produceState<Long?>(null, path) {
        value = path?.let { withContext(Dispatchers.IO) { File(it).length().takeIf { size -> size > 0 } } }
    }
    return bytes
}

@Composable
internal fun CopyLines(download: DownloadState, home: HomeJob?, modifier: Modifier = Modifier) {
    val copies = itemCopies(download, rememberCopyBytes(download), home)
    if (copies.isEmpty()) return
    Column(modifier) {
        copies.forEach { copy ->
            Text(
                text = copy.rowText(),
                style = MaterialTheme.typography.labelSmall,
                color = if (copy.place == CopyPlace.PI) {
                    MaterialTheme.colorScheme.primary
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                },
                modifier = Modifier.testTag(if (copy.place == CopyPlace.PI) PI_COPY_TAG else PHONE_COPY_TAG),
            )
        }
    }
}

const val PHONE_COPY_TAG = "copy-phone"
const val PI_COPY_TAG = "copy-pi"
