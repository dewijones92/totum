package com.dewijones92.totum.ui.library

import android.content.res.Resources
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.dewijones92.totum.R
import com.dewijones92.totum.domain.formatBytes

/** All downloads together: how many run, wait and failed, and how much of them is still to come (ADR 346). */
internal data class DownloadsSum(
    val running: Int,
    val waiting: Int,
    val failed: Int,
    val bytesToCome: Long,
    /** How many of them have not told their size yet, so that [bytesToCome] is only the least there is. */
    val sizesNotKnown: Int,
    val freeBytes: Long? = null,
    val mobileBytesToday: Long? = null,
) {
    val isEmpty: Boolean get() = running + waiting + failed == 0
}

internal fun sumOf(downloads: RunningDownloads, failed: Int, freeBytes: Long?, mobileBytesToday: Long?): DownloadsSum {
    val waiting = downloads.active.count { it.waiting } + downloads.retrying.size
    return DownloadsSum(
        running = downloads.count - waiting,
        waiting = waiting,
        failed = failed,
        bytesToCome = downloads.active.sumOf { one -> ((one.totalBytes ?: 0) - one.bytes).coerceAtLeast(0) },
        sizesNotKnown = downloads.active.count { it.totalBytes == null } + downloads.retrying.size,
        freeBytes = freeBytes,
        mobileBytesToday = mobileBytesToday,
    )
}

internal fun DownloadsSum.words(resources: Resources): List<String> = listOfNotNull(
    running.takeIf { it > 0 }?.let { resources.getString(R.string.downloads_sum_running, it) },
    waiting.takeIf { it > 0 }?.let { resources.getString(R.string.downloads_sum_waiting, it) },
    failed.takeIf { it > 0 }?.let { resources.getString(R.string.downloads_sum_failed, it) },
    toCome(resources),
    freeBytes?.let { resources.getString(R.string.downloads_sum_free, formatBytes(it)) },
    mobileBytesToday?.let { resources.getString(R.string.downloads_sum_mobile, formatBytes(it)) },
)

private fun DownloadsSum.toCome(resources: Resources): String? = when {
    bytesToCome == 0L -> null
    sizesNotKnown == 0 -> resources.getString(R.string.downloads_sum_to_come, formatBytes(bytesToCome))
    else -> resources.getQuantityString(
        R.plurals.downloads_sum_to_come_at_least,
        sizesNotKnown,
        formatBytes(bytesToCome),
        sizesNotKnown,
    )
}

internal fun LazyListScope.downloadsSum(sum: DownloadsSum) {
    if (sum.isEmpty) return
    item(key = DOWNLOADS_SUM_TAG) {
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(14.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
            modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp)
                .semantics(mergeDescendants = true) {}.testTag(DOWNLOADS_SUM_TAG),
        ) {
            sum.words(LocalResources.current).forEach { fact ->
                Text(
                    text = fact,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

internal const val DOWNLOADS_SUM_TAG = "downloads-sum"
