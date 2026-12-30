package com.dewijones92.totum.playback.cast

import java.util.concurrent.ScheduledExecutorService
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.TimeUnit

/** Asks a device again and again how far it is, for as long as its item is to be followed. */
internal class DevicePoll(
    private val scheduler: ScheduledExecutorService?,
    private val everyMs: Long,
    private val ask: () -> Unit,
) {
    private var task: ScheduledFuture<*>? = null

    fun follow(wanted: Boolean) {
        if (wanted == (task != null)) return
        task?.cancel(false)
        task = if (wanted) {
            scheduler?.scheduleWithFixedDelay({ runCatching(ask) }, everyMs, everyMs, TimeUnit.MILLISECONDS)
        } else {
            null
        }
    }
}
