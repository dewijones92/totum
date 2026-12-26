package com.dewijones92.totum.data.download

import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.domain.DownloadState
import com.dewijones92.totum.domain.DownloadedMedia
import com.dewijones92.totum.domain.MediaItem
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.StoppedAt
import com.dewijones92.totum.domain.pictureStopped
import com.dewijones92.totum.domain.pictureStoppedAt
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.io.File
import java.util.concurrent.ConcurrentHashMap

internal class Upgrades(
    private val downloadDir: File,
    private val notes: DownloadNotes,
    private val clockMs: () -> Long,
) {

    private val kept = ConcurrentHashMap<MediaItemId, DownloadState.Downloaded>()
    private val askedAt = ConcurrentHashMap<MediaItemId, Long>()
    private val waiting = MutableStateFlow(notes.upgradeIds())

    val pending: StateFlow<Set<MediaItemId>> = waiting.asStateFlow()

    val failed: StateFlow<Map<MediaItemId, FailedUpgrade>> get() = notes.failedUpgrades.now

    fun copyKeptFor(id: MediaItemId): DownloadState.Downloaded? = kept[id]

    fun soundOnlyAsked(id: MediaItemId): Boolean? = notes.upgradeSoundOnly(id)

    fun lastAsked(id: MediaItemId): Boolean? = soundOnlyAsked(id) ?: failed.value[id]?.soundOnly

    fun begun(id: MediaItemId, copy: DownloadState.Downloaded, audioOnly: Boolean) {
        kept[id] = copy
        askedAt[id] = clockMs()
        notes.failedUpgrades.remove(id)
        remember(id, audioOnly)
    }

    fun fetchedAfresh(id: MediaItemId, audioOnly: Boolean) {
        notes.failedUpgrades.remove(id)
        if (!audioOnly) ended(id)
    }

    fun videoWantedAfterTheSound(id: MediaItemId) = remember(id, audioOnly = false)

    private fun remember(id: MediaItemId, audioOnly: Boolean) {
        notes.upgrade(id, audioOnly)
        waiting.update { notes.upgradeIds() }
    }

    fun ended(id: MediaItemId) {
        kept.remove(id)
        notes.upgrade(id, null)
        waiting.update { notes.upgradeIds() }
    }

    fun gaveUp(media: MediaItem, copy: DownloadState.Downloaded, why: String) {
        soundOnlyAsked(media.id)?.let { sound ->
            val asked = askedAt.remove(media.id) ?: clockMs()
            notes.failedUpgrades.put(media.id, FailedUpgrade(DownloadState.Failed(why), sound, asked))
        }
        val dropped = clearFiles(media.id, streamsToo = DownloadState.Failed(why).pictureStoppedAt == null)
        ended(media.id)
        Diag.warn(
            "download",
            "${media.title}: the new download failed ($why); the ${copy.word} copy is kept, " +
                "${dropped}B of the new one dropped",
        )
    }

    fun dropFirstParts(id: MediaItemId) {
        val file = File(downloadDir, DownloadFileNames.current(id))
        file.dropPartialDownload()
        file.engineWorkDir().deleteRecursively()
        file.keptStreamsDir().deleteRecursively()
    }

    fun clearFiles(id: MediaItemId, streamsToo: Boolean = true): Long =
        File(downloadDir, DownloadFileNames.currentUpgrade(id)).scrub(streamsToo)

    fun soundLandedWithout(id: MediaItemId, stoppedAt: StoppedAt) = notes.failedUpgrades.put(
        id,
        FailedUpgrade(pictureStopped(stoppedAt), soundOnly = false, clockMs()),
    )

    fun landed(media: MediaItem, state: DownloadState.Downloaded, final: File): DownloadState.Downloaded {
        val fetched = File(state.localPath)
        if (fetched.path == final.path) return state
        if (!fetched.exists()) {
            Diag.warn(
                "download",
                "${media.title}: finished, but ${fetched.name} is not on the disk; left as reported",
            )
            return state
        }
        final.delete()
        if (!fetched.renameTo(final)) fetched.copyTo(final, overwrite = true).also { fetched.delete() }
        Diag.log("download", "${media.title}: the new copy replaced the old one at ${final.name}")
        return state.copy(localPath = final.path)
    }

    fun clearLeftovers() {
        val nowMs = clockMs()
        downloadDir.listFiles { file -> file.name.endsWith(STREAMS_SUFFIX) }?.forEach { it.dropIfOutlived(nowMs) }
        downloadDir.listFiles { file -> UPGRADE_MARK in file.name }?.forEach { half ->
            val owned = notes.upgradeIds().any { id ->
                DownloadFileNames.currentUpgrade(id).substringBefore(UPGRADE_MARK) ==
                    half.name.substringBefore(UPGRADE_MARK)
            }
            if (owned) {
                Diag.log(
                    "download",
                    "dewidebug ${half.name} (${half.sizeOfTree()}B) belongs to an upgrade still to be finished; kept",
                )
            } else {
                Diag.warn(
                    "download",
                    "an upgrade the app died during left ${half.name} (${half.sizeOfTree()}B); " +
                        "cleared, the old copy is kept",
                )
                half.deleteRecursively()
            }
        }
    }
}

internal fun DownloadState.withPictureOf(failed: FailedUpgrade?): DownloadState {
    val stoppedAt = failed?.failure?.pictureStoppedAt ?: return this
    return if (this is DownloadState.Downloaded && audioOnly) copy(pictureStoppedAt = stoppedAt) else this
}

internal fun DownloadedMedia.withPictureOf(failed: FailedUpgrade?): DownloadedMedia {
    val stoppedAt = failed?.failure?.pictureStoppedAt ?: return this
    return if (audioOnly) copy(pictureStoppedAt = stoppedAt) else this
}

internal fun Upgrades.soundIsAllThatIsWanted(id: MediaItemId, audioOnly: Boolean): Boolean =
    audioOnly && soundOnlyAsked(id) != false

internal fun Upgrades.onlyItsSoundLanded(id: MediaItemId, held: DownloadState): Boolean =
    held is DownloadState.Downloaded && held.audioOnly && soundOnlyAsked(id) == null

internal val DownloadState.Downloaded.word: String get() = if (audioOnly) "sound" else "full"
