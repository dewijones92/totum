package com.dewijones92.totum.playback

import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withTimeoutOrNull

internal class StandstillWatch(
    private val limitMs: Long,
    private val checkMs: Long,
    private val excused: () -> Boolean,
) {
    suspend fun <T : Any> run(moved: () -> Long, work: suspend () -> T): T? = coroutineScope {
        val job = async { runCatching { work() } }
        var last = moved()
        var stillMs = 0L
        while (withTimeoutOrNull(checkMs) { job.join() } == null) {
            val now = moved()
            stillMs = if (now != last || excused()) 0L else stillMs + checkMs
            last = now
            if (stillMs >= limitMs) {
                job.cancel()
                job.join()
                return@coroutineScope null
            }
        }
        job.await().getOrThrow()
    }
}
