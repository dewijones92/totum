package com.dewijones92.totum.data.download

import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.domain.DownloadState
import com.dewijones92.totum.domain.MediaItem
import com.dewijones92.totum.domain.MediaItemId
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

internal class StrandedRecovery(
    private val store: DownloadStore,
    private val notes: DownloadNotes,
    private val upgrades: Upgrades,
    private val ifIdle: suspend (MediaItemId, suspend () -> Unit) -> Boolean,
    private val startAgain: suspend (DownloadRequest, AskedHeight?, DownloadOrigin) -> Unit,
    private val tell: (DownloadEvent) -> Unit,
) {
    private val oneAtATime = Mutex()
    private val givenUp = mutableListOf<MediaItem>()

    suspend fun run(): StrandedDownloads = oneAtATime.withLock {
        val restarted = mutableListOf<MediaItemId>()
        val failed = mutableListOf<MediaItemId>()
        val dropped = mutableListOf<MediaItemId>()
        val withdrawn = mutableListOf<MediaItemId>()
        store.observeAll().first()
            .filterValues { it is DownloadState.Downloading }
            .keys.forEach { id ->
                if (!ifStranded(id) {}) return@forEach
                val request = store.request(id)
                if (request == null) {
                    Diag.warn("download", "dropping interrupted download ${id.value}: no record of what it was")
                    untilWritten("dropping ${id.value}") { store.remove(id) }
                    dropped += id
                } else {
                    when (resumeOrFail(request)) {
                        Recovered.RESTARTED -> restarted += id
                        Recovered.LEFT_FAILED -> failed += id
                        Recovered.WITHDRAWN -> withdrawn += id
                    }
                }
            }
        upgrades.pending.value.forEach { id -> ifIdle(id) { if (upgradeAgain(id)) restarted += id } }
        givenUp.forEach { tell(DownloadEvent(it, DownloadState.Failed(INTERRUPTED))) }
        givenUp.clear()
        StrandedDownloads(restarted, failed, dropped, withdrawn)
    }

    private suspend fun ifStranded(id: MediaItemId, act: suspend () -> Unit): Boolean {
        var stranded = false
        ifIdle(id) {
            stranded = store.get(id) is DownloadState.Downloading
            if (stranded) act()
        }
        return stranded
    }

    private suspend fun upgradeAgain(id: MediaItemId): Boolean {
        val audioOnly = upgrades.soundOnlyAsked(id) ?: return false
        val state = store.get(id)
        val request = store.request(id)
        if (state !is DownloadState.Downloaded || request == null) {
            Diag.log("download", "dewidebug ${id.value}: the copy to be replaced is gone, so its new download ends")
            upgrades.clearFiles(id)
            upgrades.ended(id)
            return false
        }
        val media = request.item.item
        val attempt = notes.restarts.of(id) + 1
        if (attempt > MAX_RESUMES) {
            upgrades.gaveUp(media, state, INTERRUPTED)
            gaveUp(media)
            return false
        }
        val height = notes.height(id)
        Diag.log(
            "download",
            "dewidebug \"${media.title}\": its new copy was interrupted by the app stopping; fetching it again " +
                "(fresh start $attempt of $MAX_RESUMES) audioOnly=$audioOnly maxHeight=${height ?: "best"}; " +
                "the ${state.word} copy stays until it lands",
        )
        notes.restarts.startedAgain(id)
        startAgain(request.copy(audioOnly = audioOnly), height, notes.originOf(id))
        return true
    }

    private enum class Recovered { RESTARTED, LEFT_FAILED, WITHDRAWN }

    private suspend fun resumeOrFail(request: DownloadRequest): Recovered {
        val id = request.item.item.id
        val title = request.item.item.title
        val attempt = notes.restarts.of(id) + 1
        if (attempt > MAX_RESUMES) {
            Diag.warn(
                "download",
                "\"$title\" was interrupted by the app stopping again: $MAX_RESUMES fresh starts began to fetch " +
                    "and moved nothing; left for Retry",
            )
            val audioOnly = upgrades.soundIsAllThatIsWanted(id, request.audioOnly)
            val written = untilWritten("the interruption of \"$title\"") {
                ifStranded(id) {
                    if (audioOnly != request.audioOnly) upgrades.dropFirstParts(id)
                    store.put(request.item, DownloadState.Failed(INTERRUPTED), audioOnly)
                    upgrades.ended(id)
                }
            }
            if (written) gaveUp(request.item.item)
            return if (written) Recovered.LEFT_FAILED else withdrawn(title)
        }
        val height = notes.height(id)
        Diag.log(
            "download",
            "\"$title\" was interrupted by the app stopping; starting it again (fresh start $attempt of " +
                "$MAX_RESUMES) audioOnly=${request.audioOnly} maxHeight=${height ?: "best"}",
        )
        val origin = notes.originOf(id)
        val started = untilWritten("the fresh start of \"$title\"") {
            ifStranded(id) {
                notes.restarts.startedAgain(id)
                startAgain(request, height, origin)
            }
        }
        return if (started) Recovered.RESTARTED else withdrawn(title)
    }

    private fun gaveUp(media: MediaItem) {
        notes.restarts.forget(media.id)
        givenUp += media
    }

    private fun withdrawn(title: String): Recovered {
        Diag.log(
            "download",
            "dewidebug \"$title\": deleted, cancelled or asked for again while its recovery waited; left as it is",
        )
        return Recovered.WITHDRAWN
    }

    private companion object {
        /**
         * Why an in-flight download is failed at startup. Deliberately worded so that
         * `DownloadState.Failed.isPermanent` does not match it: the app stopping says nothing at all
         * about the media, so asking again is exactly the right thing to do.
         */
        const val INTERRUPTED = "the app stopped before the download finished"

        const val MAX_RESUMES = 2
    }
}
