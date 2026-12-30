package com.dewijones92.totum.ui.common

import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import com.dewijones92.totum.R
import com.dewijones92.totum.data.home.HomeJob
import com.dewijones92.totum.data.home.HomeJobState
import com.dewijones92.totum.data.home.busy
import com.dewijones92.totum.data.home.retrying
import com.dewijones92.totum.data.home.transfer
import com.dewijones92.totum.domain.DownloadFailureCause
import com.dewijones92.totum.domain.DownloadState
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.Transfer
import com.dewijones92.totum.domain.TransferPlace
import com.dewijones92.totum.domain.cause
import com.dewijones92.totum.domain.percentOf

internal class HomeRowOffers(
    val copyNow: Boolean,
    val retry: Boolean,
    @param:StringRes val retryWords: Int,
    @param:StringRes val remove: Int,
)

internal object HomeRow {
    @StringRes
    fun doneWords(onPhone: Boolean, copiesItself: Boolean): Int =
        when {
            onPhone -> R.string.home_state_done_on_phone
            copiesItself -> R.string.home_state_done
            else -> R.string.home_state_done_kept
        }

    fun offers(job: HomeJob, local: DownloadState): HomeRowOffers = HomeRowOffers(
        copyNow = job.state == HomeJobState.DONE && local !is DownloadState.Downloading &&
            (local !is DownloadState.Downloaded || local.audioOnly && !job.audioOnly),
        retry = job.state == HomeJobState.FAILED || job.retrying,
        retryWords = when {
            job.retrying -> R.string.downloads_retry_now
            job.stoppedAtAFilm -> R.string.downloads_fetch_anyway
            else -> R.string.downloads_retry
        },
        remove = if (job.state == HomeJobState.DONE) R.string.home_delete else R.string.cancel,
    )
}

private val HomeJob.stoppedAtAFilm: Boolean
    get() = error?.let { DownloadState.Failed(it).cause } == DownloadFailureCause.TOO_BIG_FOR_SOUND

@Composable
internal fun homeStateText(job: HomeJob): String = homeStateText(job, onPhone = false)

@Composable
internal fun homeStateText(job: HomeJob, onPhone: Boolean, stale: Boolean = false): String =
    if (stale && (job.busy || job.retrying)) {
        staleBusyText(job)
    } else {
        retryingText(job) ?: job.transfer()?.let { transferText(it) }
            ?: stringResource(HomeRow.doneWords(onPhone, copiesItself(MediaItemId(job.id))))
    }

@Composable
private fun staleBusyText(job: HomeJob): String = when {
    job.state == HomeJobState.DOWNLOADING -> {
        val percent = percentOf(job.bytes, job.totalBytes)
        if (percent != null) {
            stringResource(R.string.home_state_stale_downloading, percent)
        } else {
            stringResource(R.string.home_state_stale_waiting)
        }
    }
    else -> stringResource(R.string.home_state_stale_waiting)
}

@Composable
private fun retryingText(job: HomeJob): String? {
    val retry = job.retry ?: return null
    val route = transferRoute(
        LocalResources.current,
        Transfer.waiting(TransferPlace.WEB, TransferPlace.PI),
    )
    return stringResource(
        R.string.transfer_retrying,
        route,
        retry.attempt,
        retry.of,
        clockTime(retry.atEpochMs),
        job.error.orEmpty(),
    )
}

@Composable
private fun copiesItself(id: MediaItemId): Boolean {
    val home = LocalHomeDownloads.current ?: return false
    val kept = home.kept.collectAsState().value
    return home.copiesByItself && id.value !in kept
}
