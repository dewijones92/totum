package com.dewijones92.totum.queue

import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.data.download.DownloadManager
import com.dewijones92.totum.domain.DownloadPhase
import com.dewijones92.totum.domain.DownloadState
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.PlayHandle
import com.dewijones92.totum.domain.PlayableItem
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.transformLatest
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean

internal class WhileYouTubeAsksToWait(private val downloads: DownloadManager, private val mostWaiting: Int) {

    private val mayWait = MutableStateFlow(mostWaiting)
    private val oneMayTry = AtomicBoolean(false)
    private val askedFor: MutableSet<MediaItemId> = ConcurrentHashMap.newKeySet()

    @Volatile
    private var enoughWaitNow = false

    @OptIn(ExperimentalCoroutinesApi::class)
    val lookAgain: Flow<Unit> = combine(downloads.observeDownloads().onEach(::noteLandings), mayWait, ::enoughWaitIn)
        .distinctUntilChanged()
        .onEach { enoughWaitNow = it }
        .mapLatest { enough -> enough.also { if (!it) delay(ASKED_AGAIN_WITHIN_MS) } }
        .onStart { emit(false) }
        .distinctUntilChanged()
        .transformLatest { enough ->
            emit(Unit)
            while (enough) {
                delay(ONE_TRIES_EVERY_MS)
                oneMayTry.set(true)
                emit(Unit)
            }
        }

    suspend fun holdsBack(item: PlayableItem): Boolean {
        if (item.handle !is PlayHandle.Video || !enoughWait()) return false
        val tries = oneMayTry.compareAndSet(true, false)
        if (tries) {
            Diag.log(
                "download",
                "dewidebug ${item.item.id.value} is asked for although ${mayWait.value} videos wait for YouTube: " +
                    "one an hour shows whether the signed-in route still brings some",
            )
        }
        return !tries
    }

    fun asksFor(item: PlayableItem) {
        if (item.handle is PlayHandle.Video) askedFor += item.item.id
    }

    private fun noteLandings(states: Map<MediaItemId, DownloadState>) {
        val landed = askedFor.filter { states[it] is DownloadState.Downloaded }
        if (landed.isEmpty()) return
        askedFor.removeAll(landed.toSet())
        val before = mayWait.value
        mayWait.value = waitingIn(states) + mostWaiting
        if (mayWait.value > before) {
            Diag.log(
                "download",
                "dewidebug ${landed.joinToString { it.value }} landed while others wait for YouTube, so videos are " +
                    "asked for until $mostWaiting more in a row must wait [mayWait=$before -> ${mayWait.value}]",
            )
        }
    }

    private suspend fun enoughWait(): Boolean =
        enoughWaitNow || enoughWaitIn(downloads.observeDownloads().first(), mayWait.value)

    private fun enoughWaitIn(states: Map<MediaItemId, DownloadState>, most: Int): Boolean = waitingIn(states) >= most

    private fun waitingIn(states: Map<MediaItemId, DownloadState>): Int = states.values.count { it.wasToldToWait }

    private companion object {
        const val ASKED_AGAIN_WITHIN_MS = 60_000L
        const val ONE_TRIES_EVERY_MS = 60 * 60_000L
    }
}

internal val DownloadState.wasToldToWait: Boolean
    get() = this is DownloadState.Downloading && (phase as? DownloadPhase.RetryingIn)?.toldToWait == true
