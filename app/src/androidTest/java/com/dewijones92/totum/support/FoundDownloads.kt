package com.dewijones92.totum.support

import android.util.Log
import com.dewijones92.totum.di.AppContainer
import com.dewijones92.totum.domain.MediaItemId
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking

internal class FoundDownloads private constructor(
    private val downloaded: Set<MediaItemId>,
    private val cancelled: Set<MediaItemId>,
) {

    fun putBack(app: AppContainer): String? = runBlocking {
        val manager = app.downloadManager
        val now = manager.observeDownloads().first().keys
        val started = now - downloaded
        started.forEach { id ->
            manager.cancel(id)
            manager.delete(id)
        }
        val forgotten = manager.cancelledByUser.value - cancelled
        manager.forgetCancelled(forgotten)
        val lost = downloaded - now
        Log.i(
            "LeavesTheAppAsItFound",
            "dewidebug downloads: ${started.size} started by the test were deleted, ${forgotten.size} cancel(s) " +
                "forgotten, ${lost.size} that existed before were deleted by the test and cannot be restored $lost",
        )
        null
    }

    companion object {
        fun take(app: AppContainer): FoundDownloads = runBlocking {
            FoundDownloads(
                downloaded = app.downloadManager.observeDownloads().first().keys,
                cancelled = app.downloadManager.cancelledByUser.value,
            )
        }
    }
}
