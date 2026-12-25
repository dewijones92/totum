package com.dewijones92.totum.video

import com.dewijones92.totum.common.Diag
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

internal class AccountReadsWhileShown(
    private val screenShown: StateFlow<Boolean>,
    private val refresh: suspend () -> Unit,
    private val everyMs: Long = EVERY_MS,
) {
    fun start(scope: CoroutineScope): Job = scope.launch {
        screenShown.collectLatest { shown ->
            Diag.log(
                "yt-sync",
                "dewidebug the account's watched positions are " +
                    (if (shown) "re-read when old, " else "left alone, ") +
                    "a Totum screen shown=$shown [every ${everyMs}ms while shown; a video that starts reads them too]",
            )
            while (shown) {
                refresh()
                delay(everyMs)
            }
        }
    }

    companion object {
        const val EVERY_MS = AccountResumePositions.STALE_AFTER_MS + 1_000L
    }
}
