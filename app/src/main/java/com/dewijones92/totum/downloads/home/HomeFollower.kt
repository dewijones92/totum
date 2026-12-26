package com.dewijones92.totum.downloads.home

import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.data.backup.titleOf
import com.dewijones92.totum.data.backup.toPlayable
import com.dewijones92.totum.data.download.DownloadManager
import com.dewijones92.totum.data.download.DownloadOrigin
import com.dewijones92.totum.data.download.withDownloadOrigin
import com.dewijones92.totum.data.home.HomeJob
import com.dewijones92.totum.data.home.HomeJobFolds
import com.dewijones92.totum.data.home.HomeJobState
import com.dewijones92.totum.data.home.busy
import com.dewijones92.totum.domain.DownloadState
import com.dewijones92.totum.domain.ItemShields
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.pictureStoppedAt
import com.dewijones92.totum.downloads.FailedAskGate
import com.dewijones92.totum.operations.OperationEnd
import com.dewijones92.totum.operations.OperationKind
import com.dewijones92.totum.operations.Operations
import com.dewijones92.totum.operations.Retrying
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.mapNotNull
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.launch
import java.util.concurrent.ConcurrentHashMap

private const val FAILURE_CHARS = 120

internal class HomeReporting(
    val operations: Operations,
    val notices: HomeNotices,
    val cancelAtHome: (MediaItemId) -> Unit,
)

internal class HomeFollower(
    private val known: StateFlow<Map<MediaItemId, HomeJob>>,
    private val downloads: DownloadManager,
    private val reporting: HomeReporting,
    private val phone: PhoneSide,
    private val scope: CoroutineScope,
) {
    private val tracked = ConcurrentHashMap.newKeySet<String>()
    private val seenBusy = ConcurrentHashMap.newKeySet<String>()
    private val announced = ConcurrentHashMap.newKeySet<String>()

    suspend fun followAll(jobs: Collection<HomeJob>, rows: Collection<HomeJob> = jobs) {
        jobs.forEach { job ->
            if (job.busy) {
                seenBusy.add(job.id)
                if (tracked.add(job.id)) strip(job)
            }
            if (job.state == HomeJobState.DONE && job.id in seenBusy && announced.add(job.id)) {
                reporting.notices.ready(ItemShields.titleOf(job.item))
            }
        }
        copyWhatIsReady(rows)
    }

    private fun strip(job: HomeJob) = scope.launch {
        var finished = false
        try {
            reporting.operations.track(
                "home:${job.id}",
                OperationKind.HOME_DOWNLOAD,
                ItemShields.titleOf(job.item),
            ) { progress ->
                val end = known.map { it[MediaItemId(job.id)] }
                    .onEach {
                        progress.report(step = it?.percent() ?: 0, steps = PERCENT)
                        progress.retrying(
                            it?.retry?.let { r -> Retrying(r.attempt, r.of, r.atEpochMs, it.error.orEmpty()) }
                        )
                    }
                    .mapNotNull { endOf(it) }
                    .first()
                finished = true
                end
            }
        } finally {
            tracked.remove(job.id)
            if (!finished) {
                Diag.log(TAG, "\"${job.item.title}\": stopped from the strip; cancelling it at home")
                reporting.cancelAtHome(MediaItemId(job.id))
            }
        }
    }

    private fun endOf(now: HomeJob?): OperationEnd? = when (now?.state) {
        null -> OperationEnd.Nothing
        HomeJobState.DONE -> OperationEnd.Done(1)
        HomeJobState.FAILED -> if (now.retry != null) null else OperationEnd.Failed(now.error ?: "failed on the Pi")
        else -> null
    }

    private suspend fun copyWhatIsReady(rows: Collection<HomeJob>) {
        val ready = rows.filter { it.state == HomeJobState.DONE }
        if (ready.isEmpty()) return
        if (!phone.copyOnWifi()) {
            Diag.log(TAG, "${ready.size} ready at home; copying to the phone by itself is off")
            return
        }
        if (!phone.unmetered()) {
            Diag.log(TAG, "${ready.size} ready at home; not copying on a metered network")
            return
        }
        val local = downloads.observeDownloads().first()
        val kept = phone.kept.ids.value
        val all = known.value.values
        val cancelled = downloads.cancelledByUser.value
        ready.filter { job -> job.id !in kept && wanted(job, local[MediaItemId(job.id)]) }
            .filter { job -> !cancelledByYou(job, cancelled) }
            .filter { job -> !sameFileAlreadyOnPhone(job, all, local) }
            .filter { job -> !failedBefore(job, local[MediaItemId(job.id)]) }
            .forEach { job ->
                val item = job.item.toPlayable() ?: return@forEach
                Diag.log(
                    TAG,
                    "\"${job.item.title}\": copying from home to the phone (unmetered; Wi-Fi only if it retries)"
                )
                withDownloadOrigin(DownloadOrigin.WIFI_ONLY) { downloads.download(item, audioOnly = job.audioOnly) }
            }
    }

    private fun cancelledByYou(job: HomeJob, cancelled: Set<MediaItemId>): Boolean {
        if (MediaItemId(job.id) !in cancelled) return false
        if (announcedCancelled.add(job.id)) {
            Diag.log(
                TAG,
                "dewidebug \"${job.item.title}\": ready at home but not copied to the phone by itself, " +
                    "you cancelled its download; Copy now still copies it",
            )
        }
        return true
    }

    private val announcedCancelled = ConcurrentHashMap.newKeySet<String>()

    private val failedAsks = FailedAskGate()

    private val announcedFailed = ConcurrentHashMap.newKeySet<String>()

    private fun failedBefore(job: HomeJob, onPhone: DownloadState?): Boolean {
        val failure = onPhone as? DownloadState.Failed ?: failedOverTheSound(job, onPhone) ?: return false
        val skip = failedAsks.skipFor(MediaItemId(job.id), failure) ?: return false
        if (announcedFailed.add("${job.id}/${skip.label}")) {
            Diag.log(
                TAG,
                "dewidebug \"${job.item.title}\": ready at home but not copied to the phone by itself " +
                    "(${skip.label}): ${skip.say}; Copy now still copies it",
            )
        }
        return true
    }

    private fun failedOverTheSound(job: HomeJob, onPhone: DownloadState?): DownloadState.Failed? {
        if (onPhone !is DownloadState.Downloaded) return null
        val failed = downloads.failedUpgrades.value[MediaItemId(job.id)]
            ?.takeIf { !it.soundOnly && it.failure.pictureStoppedAt == null } ?: return null
        val finishedAt = job.finishedAtEpochMs
        if (finishedAt == null || finishedAt <= failed.askedAtEpochMs) return failed.failure
        Diag.log(
            TAG,
            "dewidebug \"${job.item.title}\": the Pi has finished it again since its copy to the phone failed " +
                "(${failed.failure.reason.take(FAILURE_CHARS)}), so the new file is copied",
        )
        return null
    }

    private fun sameFileAlreadyOnPhone(
        job: HomeJob,
        all: Collection<HomeJob>,
        local: Map<MediaItemId, DownloadState>,
    ): Boolean {
        val twin = HomeJobFolds.siblingsOf(job, all).firstOrNull { sibling ->
            local[MediaItemId(sibling.id)].let { it is DownloadState.Downloaded || it is DownloadState.Downloading }
        } ?: return false
        Diag.log(
            TAG,
            "dewidebug home dedupe: \"${job.item.title}\" (${job.id}) is not copied to the phone, " +
                "its file is already there as ${twin.id}",
        )
        return true
    }

    private fun wanted(job: HomeJob, onPhone: DownloadState?): Boolean = when (onPhone) {
        null, DownloadState.NotDownloaded, is DownloadState.Failed -> true
        is DownloadState.Downloaded -> onPhone.audioOnly && !job.audioOnly
        is DownloadState.Downloading -> false
    }
}
