package com.dewijones92.totum.ui.search

import com.dewijones92.totum.data.home.HomeJob
import com.dewijones92.totum.data.home.HomeJobState
import com.dewijones92.totum.data.home.PiKnowledge
import com.dewijones92.totum.data.home.busy
import com.dewijones92.totum.domain.CopyForm
import com.dewijones92.totum.domain.DownloadState
import com.dewijones92.totum.domain.KeptCopy
import com.dewijones92.totum.domain.KeptWhere
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.TorrentIds
import com.dewijones92.totum.domain.keptWhere
import com.dewijones92.totum.domain.percentOf

internal sealed interface TorrentAtHome {
    data class Downloading(val percent: Int?, val running: List<MediaItemId> = emptyList()) : TorrentAtHome
    data class Ready(val copyable: List<MediaItemId>) : TorrentAtHome
    data object AlsoOnPhone : TorrentAtHome
}

internal fun torrentAtHome(
    hash: String?,
    jobs: Map<MediaItemId, HomeJob>,
    local: (MediaItemId) -> DownloadState,
): TorrentAtHome? = torrentAtHome(hash, jobs, emptySet(), local)

internal fun torrentAtHome(
    hash: String?,
    jobs: Map<MediaItemId, HomeJob>,
    extras: Set<MediaItemId>,
    local: (MediaItemId) -> DownloadState,
): TorrentAtHome? {
    hash ?: return null
    val prefix = "${TorrentIds.PREFIX}${hash.lowercase()}:"
    val all = jobs.filterKeys { it.value.startsWith(prefix) }.values
    if (all.isEmpty()) return null
    val mine = all.filter { MediaItemId(it.id) !in extras }.ifEmpty { all }
    val done = mine.filter { it.state == HomeJobState.DONE }
    val copyable = done.map { MediaItemId(it.id) }.filter { id ->
        val there = local(id)
        there !is DownloadState.Downloaded && there !is DownloadState.Downloading
    }
    val busy = mine.filter { it.busy }
    val running = busy.firstOrNull()
    return when {
        copyable.isNotEmpty() -> TorrentAtHome.Ready(copyable)
        running != null ->
            TorrentAtHome.Downloading(percentOf(running.bytes, running.totalBytes), busy.map { MediaItemId(it.id) })
        done.isNotEmpty() -> TorrentAtHome.AlsoOnPhone
        else -> null
    }
}

/** Where a torrent's files are kept, all together. Null when the result does not say which torrent it is. */
internal fun torrentKept(
    hash: String?,
    knowledge: PiKnowledge,
    extras: Set<MediaItemId>,
    phone: Map<MediaItemId, DownloadState>,
): KeptWhere? {
    val prefix = hash?.let { "${TorrentIds.PREFIX}${it.lowercase()}:" } ?: return null
    val all = ((knowledge as? PiKnowledge.Heard)?.jobs.orEmpty().keys + phone.keys).filter {
        it.value.startsWith(prefix)
    }
    val answers = all.filterNot { it in extras }.ifEmpty { all }
        .map { keptWhere(it, phone[it] ?: DownloadState.NotDownloaded, phoneBytes = null, knowledge.about(it)) }
    val copies = answers.filterIsInstance<KeptWhere.Here>().flatMap { it.copies }
    return when {
        copies.isNotEmpty() -> KeptWhere.Here(copies.groupBy { it.place }.toSortedMap().values.map(::together))
        KeptWhere.OnItsWay in answers -> KeptWhere.OnItsWay
        knowledge == PiKnowledge.Asking || KeptWhere.Asking in answers -> KeptWhere.Asking
        knowledge == PiKnowledge.NotHeard || KeptWhere.NotKnown in answers -> KeptWhere.NotKnown
        else -> KeptWhere.NotSaved
    }
}

/** Whether no file of the torrent is on its way to this device. */
internal fun noneComingHere(hash: String?, phone: Map<MediaItemId, DownloadState>): Boolean {
    val prefix = hash?.let { "${TorrentIds.PREFIX}${it.lowercase()}:" } ?: return true
    return phone.none { (id, state) -> id.value.startsWith(prefix) && state is DownloadState.Downloading }
}

private fun together(copies: List<KeptCopy>): KeptCopy {
    copies.singleOrNull()?.let { return it }
    val sizes = copies.mapNotNull { it.bytes }
    return KeptCopy(
        copies.first().place,
        CopyForm.FILES,
        bytes = sizes.sum().takeIf { sizes.size == copies.size },
    )
}
