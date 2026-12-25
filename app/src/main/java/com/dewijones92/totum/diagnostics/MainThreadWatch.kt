package com.dewijones92.totum.diagnostics

import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import com.dewijones92.totum.common.Diag
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import java.util.concurrent.atomic.AtomicLong
import kotlin.concurrent.thread

internal class MainThreadWatch(
    private val screenShown: StateFlow<Boolean>,
    private val stalls: MainThreadStalls = MainThreadStalls(log = { Diag.warn("main", it) }),
    private val tickMs: Long = TICK_MS,
) {
    fun start() {
        thread(name = "main-watch", isDaemon = true) {
            runCatching { watch() }.onFailure { Diag.warn("main", "the main-thread watch stopped", it) }
        }
        Diag.log(
            "main",
            "watching the main thread while a screen is shown: " +
                "a stall over ${MainThreadStalls.REPORT_OVER_MS}ms is logged with where it was",
        )
    }

    private fun watch() {
        val main = Handler(Looper.getMainLooper())
        val mainThread = Looper.getMainLooper().thread
        while (true) {
            if (!screenShown.value) runBlocking { screenShown.first { it } }
            val ranAt = AtomicLong(0)
            val postedAt = SystemClock.uptimeMillis()
            main.post { ranAt.set(SystemClock.uptimeMillis()) }
            Thread.sleep(tickMs)
            while (ranAt.get() == 0L) {
                stalls.sampled(mainThread.stackTrace)
                Thread.sleep(tickMs)
            }
            stalls.ended(ranAt.get() - postedAt, SystemClock.uptimeMillis())
        }
    }

    private companion object {
        const val TICK_MS = 100L
    }
}
