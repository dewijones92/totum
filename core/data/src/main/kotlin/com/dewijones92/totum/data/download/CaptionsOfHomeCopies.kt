package com.dewijones92.totum.data.download

import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.common.SubtitleTrack
import com.dewijones92.totum.common.Vitals
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.PlayableItem
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.ConcurrentHashMap

/**
 * The captions of a copy at home. Its file has none, so this phone keeps them, as it does for a download of its own.
 * Only the first play of an item waits for them, and never for long: a copy at home plays without the internet too.
 */
public class CaptionsOfHomeCopies(
    private val kept: DownloadedCaptions,
    private val scope: CoroutineScope,
    private val disk: CoroutineDispatcher = Dispatchers.IO,
    private val waitMs: Long = WAIT_MS,
) {
    private val lookingUp = ConcurrentHashMap<MediaItemId, Job>()
    private val waitedInVain = ConcurrentHashMap.newKeySet<MediaItemId>()

    public suspend fun of(item: PlayableItem): List<SubtitleTrack> {
        val id = item.item.id
        val before = onDisk(id)
        if (before.isNotEmpty()) return before
        val lookUp = lookUp(item)
        val patience = if (id in waitedInVain) 0 else waitMs
        val ended = withTimeoutOrNull(patience) { lookUp.join() } != null
        val found = if (ended) onDisk(id) else emptyList()
        if (found.isEmpty()) waitedInVain += id
        Diag.log(
            TAG,
            "dewidebug ${id.value} plays from home with captions " +
                "[found=${found.joinToString { it.languageCode }.ifEmpty { "none" }} ended=$ended " +
                "waitedUpTo=${patience}ms]",
        )
        return found
    }

    private fun lookUp(item: PlayableItem): Job {
        val id = item.item.id
        val job = lookingUp.computeIfAbsent(id) { scope.launch(start = CoroutineStart.LAZY) { keep(item) } }
        job.invokeOnCompletion { lookingUp.remove(id, job) }
        job.start()
        return job
    }

    private suspend fun keep(item: PlayableItem) {
        runCatching { kept.keep(item, audioOnly = false) }.onFailure {
            if (it is CancellationException) throw it
            Diag.warn(TAG, "dewidebug ${item.item.id.value} keeping the captions of its copy at home failed", it)
            Vitals.add("captions.keepThrew")
        }
    }

    private suspend fun onDisk(id: MediaItemId): List<SubtitleTrack> = withContext(disk) { kept.tracksFor(id) }

    private companion object {
        const val TAG = "captions"
        const val WAIT_MS = 3_000L
    }
}
