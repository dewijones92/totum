package com.dewijones92.totum.ui.library

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import com.dewijones92.totum.data.download.DownloadFolds
import com.dewijones92.totum.data.download.Folded
import com.dewijones92.totum.data.home.HomeJob
import com.dewijones92.totum.data.home.HomeJobState
import com.dewijones92.totum.data.home.busy
import com.dewijones92.totum.data.home.retrying
import com.dewijones92.totum.data.home.transfer
import com.dewijones92.totum.domain.DownloadFacts
import com.dewijones92.totum.domain.MediaItem
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.Transfer
import com.dewijones92.totum.domain.TransferPlace
import com.dewijones92.totum.domain.percentOf
import com.dewijones92.totum.domain.transfer
import com.dewijones92.totum.ui.common.ListPlace
import com.dewijones92.totum.ui.common.ToldDownload
import com.dewijones92.totum.ui.common.orNone
import com.dewijones92.totum.ui.common.told
import com.dewijones92.totum.ui.common.toldPillar

internal sealed interface ActiveDownload {
    val item: MediaItem
    val id: MediaItemId get() = item.id
    val waiting: Boolean
    val fraction: Float?
    val bytes: Long
    val totalBytes: Long?

    fun transferWords(fromPi: Boolean): Transfer

    /** [facts] are the phone's own; a download on the Pi brings those of the Pi. */
    fun told(facts: DownloadFacts?, fromPi: Boolean): ToldDownload

    class OnPhone(val entry: LibraryViewModel.InProgress) : ActiveDownload {
        override fun transferWords(fromPi: Boolean): Transfer = entry.state.transfer(fromPi)

        override fun told(facts: DownloadFacts?, fromPi: Boolean): ToldDownload =
            checkNotNull(entry.state.told(item.toldPillar, facts, fromPi)) { "a running download is always told" }

        override val item: MediaItem get() = entry.item
        override val waiting: Boolean get() = entry.isWaiting()
        override val fraction: Float? get() = entry.state.fraction
        override val bytes: Long get() = entry.state.downloadedBytes
        override val totalBytes: Long? get() = entry.state.totalBytes ?: entry.state.came?.format?.sizeBytes
    }

    class AtHome(val job: HomeJob) : ActiveDownload {
        override fun transferWords(fromPi: Boolean): Transfer =
            job.transfer() ?: Transfer.waiting(TransferPlace.WEB, TransferPlace.PI)

        override fun told(facts: DownloadFacts?, fromPi: Boolean): ToldDownload = job.told(item.toldPillar)

        override val item: MediaItem = job.mediaItem()
        override val waiting: Boolean get() = job.state == HomeJobState.WAITING
        override val fraction: Float? get() = percentOf(job.bytes, job.totalBytes)?.let { it / PERCENT }
        override val bytes: Long get() = job.bytes
        override val totalBytes: Long? get() = job.totalBytes ?: job.facts?.sizeBytes

        private companion object {
            const val PERCENT = 100f
        }
    }
}

internal class RetryRow(
    val item: MediaItem,
    val attempt: Int,
    val of: Int,
    val atMs: Long,
    val reason: String,
    val atHome: Boolean,
    val bytes: Long = 0,
    val totalBytes: Long? = null,
) {
    val id: MediaItemId get() = item.id

    fun told(facts: DownloadFacts?, onPi: HomeJob?): ToldDownload = onPi?.takeIf { atHome }?.told(item.toldPillar)
        ?: ToldDownload(
            item.toldPillar,
            if (atHome) TransferPlace.PI else TransferPlace.PHONE,
            facts.takeUnless { atHome }.orNone(),
            fault = reason,
        )
}

internal fun LibraryViewModel.Failed.told(facts: DownloadFacts?): ToldDownload =
    ToldDownload(item.toldPillar, TransferPlace.PHONE, facts.orNone(), fault = reason)

internal val HomeJob.inFlight: Boolean get() = busy || retrying

internal fun activeDownloads(
    onPhone: List<LibraryViewModel.InProgress>,
    home: Collection<HomeJob>,
    retryingOnPhone: Collection<MediaItemId> = emptySet(),
): List<ActiveDownload> {
    val phoneIds = onPhone.mapTo(mutableSetOf()) { it.id } + retryingOnPhone
    val atHome = home.filter { it.busy && !it.retrying && MediaItemId(it.id) !in phoneIds }
    return onPhone.map { ActiveDownload.OnPhone(it) } + atHome.map { ActiveDownload.AtHome(it) }
}

internal fun retryRows(
    onPhone: List<LibraryViewModel.Failed>,
    home: Collection<HomeJob>,
    inProgressOnPhone: Collection<MediaItemId> = emptySet(),
): List<RetryRow> {
    val phone = onPhone.mapNotNull { failed ->
        failed.retry?.let { RetryRow(failed.item, it.attempt, it.of, it.atMs, failed.reason, atHome = false) }
    }
    val phoneIds = phone.mapTo(mutableSetOf()) { it.id } + inProgressOnPhone
    val atHome = home.mapNotNull { job ->
        val retry = job.retry ?: return@mapNotNull null
        if (MediaItemId(job.id) in phoneIds) return@mapNotNull null
        RetryRow(
            job.mediaItem(),
            retry.attempt,
            retry.of,
            retry.atEpochMs,
            job.error.orEmpty(),
            atHome = true,
            job.bytes,
            job.totalBytes ?: job.facts?.sizeBytes,
        )
    }
    return phone + atHome
}

internal class RunningDownloads(val active: List<ActiveDownload>, val retrying: List<RetryRow>) {
    val count: Int get() = active.size + retrying.size
}

internal fun runningDownloads(
    inProgress: List<LibraryViewModel.InProgress>,
    failed: List<LibraryViewModel.Failed>,
    home: Collection<HomeJob>,
): RunningDownloads {
    val inFlight = home.filter { it.inFlight }
    val retryingOnPhone = failed.filter { it.retry != null }.map { it.item.id }
    return RunningDownloads(
        active = activeDownloads(inProgress, inFlight, retryingOnPhone),
        retrying = retryRows(failed, inFlight, inProgress.map { it.id }),
    )
}

internal class GroupSummary(
    val files: Int,
    val finished: Int,
    val running: Int,
    val waiting: Int,
    val fraction: Float?,
) {
    val total: Int get() = files + finished
}

internal fun summarise(members: List<ActiveDownload>, finishedOutsideGroup: Int): GroupSummary {
    val total = members.size + finishedOutsideGroup
    return GroupSummary(
        files = members.size,
        finished = finishedOutsideGroup,
        running = members.count { !it.waiting },
        waiting = members.count { it.waiting },
        fraction = DownloadFolds.progress(finishedOutsideGroup, total, members.map { it.fraction }),
    )
}

internal fun foldActive(list: List<ActiveDownload>): List<Folded<ActiveDownload>> =
    DownloadFolds.fold(list, { it.id.value }, { it.item.author }) { it.item.contentKind }

internal fun <T> List<Folded<T>>.fileCount(): Int = sumOf {
    when (it) {
        is Folded.One -> 1
        is Folded.Many -> it.entries.size
    }
}

internal fun Folded<ActiveDownload>.stillWorking(): Boolean = when (this) {
    is Folded.One -> !entry.waiting
    is Folded.Many -> entries.any { member -> !member.waiting }
}

internal fun finishedOutside(finishedIds: Collection<String>, activeIds: Collection<String>): Map<String, Int> {
    val active = activeIds.toSet()
    return DownloadFolds.finishedCounts(finishedIds.filterNot { it in active })
}

@Stable
internal class OpenGroups(initial: List<String> = emptyList()) {
    private val open = mutableStateListOf<String>().apply { addAll(initial) }

    fun isOpen(key: String): Boolean = key in open

    fun toggle(key: String) {
        if (!open.remove(key)) open.add(key)
    }

    fun keys(): List<String> = open.toList()

    companion object {
        val Saver = listSaver<OpenGroups, String>(save = { it.keys() }, restore = { OpenGroups(it) })
    }
}

@Composable
internal fun rememberOpenGroups(): OpenGroups = rememberSaveable(saver = OpenGroups.Saver) { OpenGroups() }

internal class GroupContext(
    val open: OpenGroups = OpenGroups(),
    val finishedByHash: Map<String, Int> = emptyMap(),
    val place: ListPlace? = null,
)
