package com.dewijones92.totum.phonemedia

import com.dewijones92.totum.common.Diag
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch

/** Logs each time the app comes to the front or leaves it while a pick runs, on the thread that counts its screens. */
internal class InFrontDuringAPick(private val screenShown: StateFlow<Boolean>, private val scope: CoroutineScope) {
    private var watching: Job? = null

    fun words(): String = if (screenShown.value) "the app is in front" else "the app is in the background"

    @Synchronized
    fun begin() {
        watching?.cancel()
        watching = scope.launch(Dispatchers.Unconfined) {
            screenShown.drop(1).collect { shown ->
                val where = if (shown) "came to the front" else "went to the background"
                Diag.log(GooglePhotosKeepAliveService.TAG, "the app $where while a pick was running")
            }
        }
    }

    @Synchronized
    fun end() {
        watching?.cancel()
        watching = null
    }
}
