package com.dewijones92.totum.queue

import com.dewijones92.totum.data.download.DownloadManager
import com.dewijones92.totum.domain.DownloadPhase
import com.dewijones92.totum.domain.DownloadState
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.PlayHandle
import com.dewijones92.totum.domain.PlayableItem
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.onStart

internal class WhileYouTubeAsksToWait(private val downloads: DownloadManager, private val mostWaiting: Int) {

    @Volatile
    private var enoughWaitNow = false

    @OptIn(ExperimentalCoroutinesApi::class)
    val enoughWait: Flow<Boolean> = downloads.observeDownloads()
        .map(::enoughWaitIn)
        .distinctUntilChanged()
        .onEach { enoughWaitNow = it }
        .mapLatest { enough -> enough.also { if (!it) delay(ASKED_AGAIN_WITHIN_MS) } }
        .onStart { emit(false) }
        .distinctUntilChanged()

    suspend fun holdsBack(item: PlayableItem): Boolean =
        item.handle is PlayHandle.Video && (enoughWaitNow || enoughWaitIn(downloads.observeDownloads().first()))

    private fun enoughWaitIn(states: Map<MediaItemId, DownloadState>): Boolean =
        states.values.count { it.wasToldToWait } >= mostWaiting

    private companion object {
        const val ASKED_AGAIN_WITHIN_MS = 60_000L
    }
}

internal val DownloadState.wasToldToWait: Boolean
    get() = this is DownloadState.Downloading && (phase as? DownloadPhase.RetryingIn)?.toldToWait == true
