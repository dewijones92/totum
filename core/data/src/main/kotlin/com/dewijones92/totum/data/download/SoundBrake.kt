package com.dewijones92.totum.data.download

import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.domain.DownloadFailureCause
import com.dewijones92.totum.domain.DownloadRoute
import com.dewijones92.totum.domain.DownloadState
import com.dewijones92.totum.domain.MediaKind
import com.dewijones92.totum.domain.NOT_FETCHED_BY_ITSELF
import com.dewijones92.totum.domain.PlayableItem
import com.dewijones92.totum.domain.SoundSize
import com.dewijones92.totum.domain.formatBytes
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.transformWhile
import java.io.File
import kotlin.coroutines.AbstractCoroutineContextElement
import kotlin.coroutines.CoroutineContext
import kotlin.time.Duration.Companion.seconds

/** A file fetched for its sound, and far too big to be only that. */
public data class TooBigForItsSound(
    val item: PlayableItem,
    val bytes: Long,
    val soundAtMost: Long,
    val route: DownloadRoute? = null,
)

/**
 * The last word on a sound-only download (ADR 345): whatever a route asked for, a file far too big to be sound is
 * noticed as soon as its size is known. What the app fetches by itself is stopped; what a person asked for goes on,
 * and they are told the size.
 */
internal class SoundBrake(
    private val stops: Boolean,
    private val tell: (TooBigForItsSound) -> Unit,
) : AbstractCoroutineContextElement(Key) {

    companion object Key : CoroutineContext.Key<SoundBrake>

    private var told = false

    /** The failure that stops this download, or null while it may go on. */
    fun stopping(item: PlayableItem, state: DownloadState): DownloadState.Failed? {
        val big = tooBig(item, state) ?: return null
        if (stops) return big.asFailure()
        if (!told) {
            told = true
            Diag.log(
                "download",
                "dewidebug ${item.item.id.value} ${big.inWords()}; a person asked for it, so it goes on",
            )
            tell(big)
        }
        return null
    }

    private fun tooBig(item: PlayableItem, state: DownloadState): TooBigForItsSound? {
        val fetching = state as? DownloadState.Downloading ?: return null
        val format = fetching.came?.format
        val length = item.item.duration ?: format?.lengthSeconds?.seconds
        val atMost = SoundSize.atMost(length, format?.carries)
        val bytes = fetching.totalBytes ?: fetching.downloadedBytes
        return TooBigForItsSound(item, bytes, atMost, fetching.came?.route).takeIf { bytes > atMost }
    }
}

internal fun TooBigForItsSound.inWords(): String =
    "is ${formatBytes(bytes)}, where its sound weighs ${formatBytes(soundAtMost)} at most"

private fun TooBigForItsSound.asFailure() = DownloadState.Failed(
    "🎬 There was only the whole film, ${formatBytes(bytes)}. Only its sound was wanted " +
        "(at most ${formatBytes(soundAtMost)}), $NOT_FETCHED_BY_ITSELF",
    DownloadFailureCause.TOO_BIG_FOR_SOUND,
)

/**
 * Every route of a sound-only download of a video passes through this once more in [DefaultDownloadManager]; a place
 * that has another route to try puts it round each of them, to hear of a stop and go on with the next.
 *
 * A podcast's own file is left alone: it is the only one there is, however big.
 *
 * [drop] deletes what the stopped route wrote. A route that shares the folder with another one must leave the other's
 * parts alone, or the next try begins that file at zero.
 */
internal fun Flow<DownloadState>.braked(
    item: PlayableItem,
    target: File,
    audioOnly: Boolean,
    drop: (File) -> Long = { it.scrub(streamsToo = false) },
): Flow<DownloadState> {
    if (!audioOnly || item.handle.pillar != MediaKind.VIDEO) return this
    val states = this
    return flow {
        val brake = currentCoroutineContext()[SoundBrake] ?: return@flow emitAll(states)
        var stopped: DownloadState.Failed? = null
        emitAll(
            states.transformWhile { state ->
                stopped = brake.stopping(item, state)
                if (stopped == null) emit(state)
                stopped == null
            },
        )
        stopped?.let { failed ->
            val dropped = drop(target)
            Diag.warn(
                "download",
                "dewidebug ${item.item.id.value} stopped, and the ${dropped}B of it dropped: ${failed.reason}",
            )
            emit(failed)
        }
    }
}
