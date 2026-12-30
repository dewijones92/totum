package com.dewijones92.totum.ui.library

import android.content.res.Resources
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.dewijones92.totum.R
import com.dewijones92.totum.common.Carries
import com.dewijones92.totum.data.home.HomeJob
import com.dewijones92.totum.data.home.HomeJobState
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.formatBytes
import com.dewijones92.totum.domain.isPaused
import com.dewijones92.totum.ui.common.DownloadRoom
import com.dewijones92.totum.ui.common.LocalDownloadFacts
import com.dewijones92.totum.ui.common.LocalDownloadRoom
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.withContext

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

/** [pictures] are those of which only the picture is known. The sound comes after it, and its size is not known. */
internal fun sumOf(
    downloads: RunningDownloads,
    failed: Int,
    freeBytes: Long?,
    mobileBytesToday: Long?,
    pictures: Set<MediaItemId> = emptySet(),
): DownloadsSum {
    val waiting = downloads.active.count { it.waiting || it.isPaused } + downloads.retrying.size
    val sizes = downloads.active.map { it.totalBytes to it.bytes } +
        downloads.retrying.map { it.totalBytes to it.bytes }
    return DownloadsSum(
        running = downloads.count - waiting,
        waiting = waiting,
        failed = failed,
        bytesToCome = sizes.sumOf { (whole, bytes) -> ((whole ?: 0) - bytes).coerceAtLeast(0) },
        sizesNotKnown = sizes.count { (whole, _) -> whole == null } +
            downloads.active.count { it.totalBytes != null && it.isOnlyThePicture(pictures) },
        freeBytes = freeBytes,
        mobileBytesToday = mobileBytesToday,
    )
}

private val ActiveDownload.isPaused: Boolean
    get() = this is ActiveDownload.OnPhone && entry.state.phase.isPaused

private fun ActiveDownload.isOnlyThePicture(pictures: Set<MediaItemId>): Boolean = when (this) {
    is ActiveDownload.OnPhone -> id in pictures
    is ActiveDownload.AtHome -> job.facts?.carries == Carries.PICTURE.name
}

/** Those that stopped on the phone, and those on the Pi that the phone does not have in its own list. */
internal fun failedInAll(onPhone: Collection<MediaItemId>, home: Collection<HomeJob>): Int =
    onPhone.size + home.count { it.state == HomeJobState.FAILED && !it.inFlight && MediaItemId(it.id) !in onPhone }

@Composable
internal fun sumNow(
    downloads: RunningDownloads,
    stopped: List<LibraryViewModel.Failed>,
    home: List<HomeJob>,
    freeBytes: Long?,
    mobileBytesToday: Long?,
): DownloadsSum {
    val failed = remember(stopped, home) { failedInAll(stopped.mapTo(HashSet()) { it.id }, home) }
    val facts = LocalDownloadFacts.current
    val pictures by remember(facts) {
        derivedStateOf { facts.value.filterValues { it.came?.format?.carries == Carries.PICTURE }.keys }
    }
    return sumOf(downloads, failed, freeBytes, mobileBytesToday, pictures)
}

/**
 * [before] is read when a download has landed. While one [runs] the space goes down, so it is read again and again.
 * Only the line of the sum asks for it, as the whole page would be drawn at every read (ADR 61).
 */
@Composable
private fun freeSpaceNow(before: Long?, runs: Boolean): Long? {
    val room = LocalDownloadRoom.current
    val reads = remember(room, runs) { if (runs) room.readAgainAndAgain() else flowOf(null) }
    val now by reads.collectAsStateWithLifecycle(null)
    return now.takeIf { runs } ?: before
}

private fun DownloadRoom.readAgainAndAgain(): Flow<Long?> = flow {
    while (true) {
        emit(withContext(Dispatchers.IO) { onPhone() })
        delay(READ_THE_SPACE_EVERY_MS)
    }
}

internal fun DownloadsSum.words(resources: Resources): List<String> = listOfNotNull(
    running.takeIf { it > 0 }?.let { resources.getQuantityString(R.plurals.downloads_sum_running, it, it) },
    waiting.takeIf { it > 0 }?.let { resources.getQuantityString(R.plurals.downloads_sum_waiting, it, it) },
    failed.takeIf { it > 0 }?.let { resources.getQuantityString(R.plurals.downloads_sum_failed, it, it) },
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
        val free = freeSpaceNow(sum.freeBytes, runs = sum.running + sum.waiting > 0)
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(14.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
            modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp)
                .semantics(mergeDescendants = true) {}.testTag(DOWNLOADS_SUM_TAG),
        ) {
            sum.copy(freeBytes = free).words(LocalResources.current).forEach { fact ->
                Text(
                    text = fact,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

internal const val READ_THE_SPACE_EVERY_MS = 5_000L
internal const val DOWNLOADS_SUM_TAG = "downloads-sum"
internal const val DOWNLOADS_PAGE = "downloads"
