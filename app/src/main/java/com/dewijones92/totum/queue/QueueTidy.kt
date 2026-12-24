package com.dewijones92.totum.queue

import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.data.download.DownloadManager
import com.dewijones92.totum.data.download.clearFailed
import com.dewijones92.totum.data.queue.QueueEdit
import com.dewijones92.totum.data.queue.QueueEntry
import com.dewijones92.totum.data.queue.QueueSnapshot
import com.dewijones92.totum.data.targets.toQueueEntry
import com.dewijones92.totum.data.targets.toTargetEntry
import com.dewijones92.totum.domain.DownloadedMedia
import com.dewijones92.totum.domain.Listening
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.PlayState
import com.dewijones92.totum.domain.asCleanupCandidate
import com.dewijones92.totum.domain.finishedAndNotQueued
import com.dewijones92.totum.domain.formatBytes
import com.dewijones92.totum.domain.listening
import com.dewijones92.totum.domain.suggestCleanup
import com.dewijones92.totum.downloads.home.deleteOnThisPhoneOnly
import com.dewijones92.totum.playback.PlaybackProgressStore
import kotlinx.coroutines.flow.first
import java.io.File
import java.time.Instant

internal enum class TidyKeep(val said: String) {
    MUSIC("music"),
    LOCKED("locked"),
    PLAYING("playing now"),
    PLAYING_GROUP("in the playing group"),
    NOT_FINISHED("not finished"),
}

internal fun tidyKeepReason(
    entry: QueueEntry,
    snapshot: QueueSnapshot,
    states: Map<MediaItemId, PlayState>,
    locked: Set<MediaItemId>,
): TidyKeep? {
    val id = entry.item.item.id
    val playing = snapshot.current
    return when {
        entry.item.item.listening == Listening.MUSIC -> TidyKeep.MUSIC
        id in locked -> TidyKeep.LOCKED
        playing?.item?.item?.id == id -> TidyKeep.PLAYING
        playing?.group?.id != null && entry.group?.id == playing.group?.id -> TidyKeep.PLAYING_GROUP
        states[id]?.isPlayed != true -> TidyKeep.NOT_FINISHED
        else -> null
    }
}

class QueueTidy(
    private val queue: PlaybackQueue,
    private val progress: PlaybackProgressStore,
    private val downloads: DownloadManager,
    private val locked: () -> Set<MediaItemId>,
    private val now: () -> Long = System::currentTimeMillis,
    private val undoStore: TidyUndoStore = TidyUndoStore(),
    private val sizeOf: (String) -> Long = { File(it).length() },
) {
    data class Result(
        val playedMoved: Int,
        val failedCleared: Int,
        val downloadsToFree: Int = 0,
        val bytesToFree: Long = 0,
    ) {
        val movedAnything: Boolean get() = playedMoved + failedCleared + downloadsToFree > 0
    }

    data class Undone(val restored: Int, val kept: Int)

    suspend fun tidy(olderThanDays: Int, why: String): Result {
        val snapshot = queue.state.value
        val states = progress.observeStates().first()
        val held = locked()
        val kept = TidyKeep.entries.associateWith { 0 }.toMutableMap()
        val finished = snapshot.entries.filter { entry ->
            tidyKeepReason(entry, snapshot, states, held)?.also { kept[it] = kept.getValue(it) + 1 } == null
        }
        val cutoff = now() - olderThanDays * MS_PER_DAY
        var undated = 0
        var tooRecent = 0
        val leaving = finished.filter { entry ->
            val playedAt = progress.lastSavedAtEpochMs(entry.item.item.id)
            when {
                playedAt == null -> false.also { undated++ }
                playedAt > cutoff -> false.also { tooRecent++ }
                else -> true
            }
        }
        Diag.log(
            "tidy",
            "dewidebug tidy ($why): ${snapshot.entries.size} queued, ${finished.size} finished talk outside the " +
                "playing group, ${leaving.size} older than $olderThanDays days leave; $tooRecent too recent, " +
                "$undated with no played date (kept); kept for other reasons: " +
                kept.entries.filter { it.value > 0 }.joinToString { "${it.key.said}=${it.value}" }.ifEmpty { "none" },
        )
        leaving.take(LISTED).forEach {
            Diag.log("tidy", "dewidebug leaves the queue: \"${it.item.item.title}\" ${it.item.item.id.value}")
        }
        val leavingIds = leaving.mapTo(HashSet()) { it.item.item.id }
        val freeing = planFrees(why, snapshot, leavingIds, states, held)
        if (leaving.isNotEmpty() || freeing.isNotEmpty()) {
            undoStore.hold(
                leaving.map { TidyUndoStore.Held(snapshot.entries.indexOf(it), it.toTargetEntry()) },
                freeing.map { TidyUndoStore.Freeing(it.id.value, it.bytes) },
            )
        }
        if (leaving.isNotEmpty()) queue.edit(QueueEdit.Remove(leavingIds.map { it.value }))
        val failed = downloads.clearFailed("queue tidy-up, $why")
        return Result(leaving.size, failed.size, freeing.size, freeing.sumOf { it.bytes }).also {
            Diag.log(
                "tidy",
                "dewidebug tidy ($why) done: ${it.playedMoved} played item(s) left the queue, " +
                    "${it.failedCleared} failed download(s) cleared, ${it.downloadsToFree} played download(s) " +
                    "(${formatBytes(it.bytesToFree)}) wait ${TidyUndoStore.UNDO_WINDOW_MS / MS_PER_MINUTE} min " +
                    "for an Undo before they are freed",
            )
        }
    }

    suspend fun commitFrees(why: String): Int {
        val batch = undoStore.takeDue(why) ?: return 0
        val snapshot = queue.state.value
        val states = progress.observeStates().first()
        val stillFree = freeable(downloads.observeDownloaded().first(), snapshot, emptySet(), states, locked())
            .associateBy { it.id }
        var freed = 0
        var freedBytes = 0L
        batch.freeing.forEach { planned ->
            val id = MediaItemId(planned.id)
            val now = stillFree[id]
            if (now == null) {
                Diag.log(
                    "tidy",
                    "dewidebug keeps ${planned.id} (${formatBytes(planned.bytes)}): it is no longer a played, " +
                        "unlocked, non-music download outside the queue, or its file is already gone",
                )
                return@forEach
            }
            val deleted = runCatching { downloads.deleteOnThisPhoneOnly(id) }
            deleted.onSuccess {
                freed++
                freedBytes += now.bytes
                Diag.log(
                    "tidy",
                    "dewidebug frees ${planned.id} (${formatBytes(now.bytes)}): $REASON_FREED home=kept " +
                        "[planned at ${formatBytes(planned.bytes)}]",
                )
            }.onFailure {
                Diag.warn("tidy", "dewidebug could not free ${planned.id} (${formatBytes(now.bytes)}): $it")
            }
        }
        Diag.log(
            "tidy",
            "dewidebug tidy ($why) freed $freed download(s) of ${batch.freeing.size} planned, " +
                "total ${formatBytes(freedBytes)}; ${batch.freeing.size - freed} kept or failed",
        )
        return freed
    }

    private class Freeable(val id: MediaItemId, val bytes: Long)

    private suspend fun planFrees(
        why: String,
        snapshot: QueueSnapshot,
        leaving: Set<MediaItemId>,
        states: Map<MediaItemId, PlayState>,
        held: Set<MediaItemId>,
    ): List<Freeable> {
        val downloaded = downloads.observeDownloaded().first()
        val freeing = freeable(downloaded, snapshot, leaving, states, held)
        val played = downloaded.filter { states[it.item.id]?.isPlayed == true }
        val queuedAfter = snapshot.entries.mapTo(HashSet()) { it.item.item.id } - leaving
        Diag.log(
            "tidy",
            "dewidebug tidy ($why): ${downloaded.size} downloaded, ${played.size} played; ${freeing.size} " +
                "(${formatBytes(freeing.sumOf { it.bytes })}) are played and outside the queue and will be freed; " +
                "kept: queued=${played.count { it.item.id in queuedAfter }} " +
                "locked=${played.count { it.item.id in held }} " +
                "music=${played.count { it.item.listening == Listening.MUSIC }}",
        )
        freeing.take(LISTED).forEach {
            Diag.log("tidy", "dewidebug will free ${it.id.value} (${formatBytes(it.bytes)}): $REASON_FREED")
        }
        return freeing
    }

    private fun freeable(
        downloaded: List<DownloadedMedia>,
        snapshot: QueueSnapshot,
        leaving: Set<MediaItemId>,
        states: Map<MediaItemId, PlayState>,
        held: Set<MediaItemId>,
    ): List<Freeable> {
        val queued = snapshot.entries.mapTo(HashSet()) { it.item.item.id } - leaving
        val candidates = downloaded
            .filter { it.item.id !in held && it.item.listening != Listening.MUSIC }
            .map { media ->
                val id = media.item.id
                media.asCleanupCandidate(sizeOf(media.localPath), states[id]?.isPlayed == true, id in queued)
            }
        val bytes = candidates.associate { it.id to it.sizeBytes }
        return suggestCleanup(candidates, Instant.ofEpochMilli(now())).finishedAndNotQueued()
            .map { Freeable(it, bytes.getValue(it)) }
    }

    fun undo(why: String): Undone {
        val batch = undoStore.take(why) ?: return Undone(0, 0)
        val restored = batch.held.sortedBy { it.index }.count { held ->
            held.entry.toQueueEntry()?.also { queue.restoreAt(held.index, it) } != null
        }
        Diag.log("tidy", "dewidebug undo ($why): $restored of ${batch.held.size} tidied item(s) put back in the queue")
        return Undone(restored, batch.freeing.size)
    }

    fun forgetUndo(why: String) = undoStore.dismiss(why)

    fun discardFrees(why: String) = undoStore.clear(why)

    private companion object {
        const val MS_PER_DAY = 86_400_000L
        const val MS_PER_MINUTE = 60_000L
        const val LISTED = 50
        const val REASON_FREED = "played and no longer in the queue"
    }
}
