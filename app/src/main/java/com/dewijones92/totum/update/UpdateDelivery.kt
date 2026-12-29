package com.dewijones92.totum.update

import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.data.update.ApkVerdict
import com.dewijones92.totum.data.update.FetchReason
import com.dewijones92.totum.data.update.Release
import com.dewijones92.totum.data.update.UpdateChoice
import com.dewijones92.totum.data.update.UpdateDownload
import com.dewijones92.totum.data.update.UpdateFiles
import com.dewijones92.totum.data.update.apkDownload
import com.dewijones92.totum.data.update.saysTheFileIsGone
import com.dewijones92.totum.domain.DownloadState
import com.dewijones92.totum.domain.PlayableItem
import com.dewijones92.totum.operations.OperationEnd
import com.dewijones92.totum.operations.OperationKind
import com.dewijones92.totum.operations.Operations
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.withContext

internal class UpdateDelivery(
    private val files: UpdateFiles,
    private val source: UpdateDownload,
    private val operations: Operations,
    private val news: UpdateNews,
    private val state: MutableStateFlow<UpdateInstall>,
    private val disk: CoroutineDispatcher,
) {
    suspend fun fetch(choice: UpdateChoice, inHand: Release?): Boolean {
        val release = choice.release
        val item = release.apkDownload()
        if (item == null) {
            if (release.app.isReplacedInPlace) {
                beingReplaced(release, "its file is not there", inHand)
            } else {
                fail(release, "the release has no ${release.app.apkName} to download", inHand)
            }
            return true
        }
        val onDisk = withContext(disk) {
            files.keepOnly(listOfNotNull(release, inHand))
            files.remember(release)
            files.verdictOn(release)
        }
        if (onDisk == ApkVerdict.Genuine) {
            Diag.log(TAG, "download: v${release.version} is already here and checks out; not fetched again")
            ready(release)
            return true
        }
        if (onDisk != null) {
            withContext(disk) { files.apkOf(release).delete() }
            Diag.warn(TAG, "dewidebug v${release.version} was here but does not check out ($onDisk); deleted")
            if (choice.reason == FetchReason.FINISHING) return false
        }
        val missing = withContext(disk) { files.missingRoomFor(release) }
        if (missing > 0) {
            fail(release, "there is not enough space: ${missing / BYTES_IN_MB + 1} MB more have to be free", inHand)
            return true
        }
        Diag.log(TAG, "download: fetching v${release.version} from ${release.apk?.url} (${release.apk?.sizeBytes}B)")
        val downloading = UpdateInstall.Downloading(release, null, choice.reason, inHand)
        state.value = downloading
        val failure = download(downloading, item)
        when {
            failure == null -> settle(release, inHand)
            choice.reason == FetchReason.FINISHING && saysTheFileIsGone(failure) -> return false
            release.app.isReplacedInPlace && saysTheFileIsGone(failure) -> beingReplaced(release, failure, inHand)
            else -> fail(release, failure, inHand)
        }
        return true
    }

    private suspend fun download(downloading: UpdateInstall.Downloading, item: PlayableItem): String? {
        val release = downloading.release
        var failure: String? = null
        val end = operations.track(release.app.key, OperationKind.UPDATE, item.item.title) { progress ->
            progress.report(step = 0, steps = PERCENT)
            progress.detail(news.why(downloading.reason))
            var lastPercent = -1
            source.download(release, item, files.apkOf(release)).collect { step ->
                when (step) {
                    is DownloadState.Downloading -> {
                        val percent = step.fraction?.let { (it * PERCENT).toInt() }
                        progress.report(step = percent ?: 0, steps = PERCENT)
                        state.value = downloading.copy(percent = percent)
                        if (percent != null && percent != lastPercent) {
                            lastPercent = percent
                            news.downloading(release, percent)
                        }
                    }
                    is DownloadState.Failed -> failure = step.reason
                    else -> Unit
                }
            }
            failure?.let { OperationEnd.Failed(it) } ?: OperationEnd.Done(1)
        }
        return (end as? OperationEnd.Failed)?.why
    }

    private suspend fun settle(release: Release, inHand: Release?) {
        val verdict = withContext(disk) { files.verdictOn(release) }
            ?: ApkVerdict.Refused("the downloaded file is not there")
        when (verdict) {
            ApkVerdict.Genuine -> ready(release)
            is ApkVerdict.BeingReplaced -> {
                withContext(disk) { files.apkOf(release).delete() }
                beingReplaced(release, "its file is already v${verdict.found}", inHand)
            }
            is ApkVerdict.Refused -> {
                withContext(disk) { files.apkOf(release).delete() }
                Diag.warn(TAG, "download: v${release.version} REFUSED, not handed to Android: ${verdict.why}")
                state.value = UpdateInstall.Refused(release, verdict.why, inHand)
                news.refused(release, verdict.why)
            }
        }
    }

    private suspend fun ready(release: Release) {
        Diag.log(TAG, "download: v${release.version} is whole and matches the installed app's package and key")
        state.value = UpdateInstall.Ready(release)
        news.ready(release)
        withContext(disk) { files.keepOnly(listOf(release)) }
    }

    private fun fail(release: Release, why: String, inHand: Release?) {
        Diag.warn(TAG, "download: v${release.version} failed: $why")
        state.value = UpdateInstall.Failed(release, why, inHand)
        news.failed(release, why)
    }

    private fun beingReplaced(release: Release, how: String, inHand: Release?) {
        Diag.warn(TAG, "dewidebug v${release.version} is being replaced just now: $how; nothing to install")
        state.value = UpdateInstall.Failed(release, BEING_REPLACED, inHand, isBeingReplaced = true)
        news.failed(release, BEING_REPLACED)
    }

    private companion object {
        const val TAG = "update"
        const val PERCENT = 100
        const val BYTES_IN_MB = 1_000_000L
        const val BEING_REPLACED = "a newer one is being put up just now, try again in a few minutes"
    }
}
