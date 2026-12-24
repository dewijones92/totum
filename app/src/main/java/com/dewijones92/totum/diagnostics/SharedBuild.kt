package com.dewijones92.totum.diagnostics

import com.dewijones92.totum.common.Diag
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * One build for everybody who asks while it runs. It belongs to [scope], not to who asked: when nobody waits for it
 * any more, as when a background pass is stopped, it still has [graceMs] to finish and be kept. After that it stops.
 */
internal class SharedBuild<T>(
    private val scope: CoroutineScope,
    private val graceMs: Long,
    private val pause: suspend (Long) -> Unit = { delay(it) },
) {
    private val lock = Any()
    private var running: Deferred<T>? = null
    private var stopping: Job? = null
    private var waiting = 0

    suspend fun await(build: suspend () -> T): T {
        val shared = synchronized(lock) {
            waiting++
            stopping?.cancel()
            running?.takeIf { it.isActive } ?: scope.async(Dispatchers.IO) { build() }.also { running = it }
        }
        try {
            return shared.await()
        } finally {
            synchronized(lock) {
                waiting--
                if (waiting == 0 && shared.isActive) stopping = stopAfterGrace(shared)
            }
        }
    }

    private fun stopAfterGrace(build: Deferred<T>): Job {
        Diag.log(
            "diagnostics",
            "dewidebug nobody waits for the state build any more; it has $graceMs ms to finish and be saved",
        )
        return scope.launch(Dispatchers.IO) {
            pause(graceMs)
            synchronized(lock) {
                if (waiting == 0 && build.isActive) {
                    Diag.log("diagnostics", "dewidebug the state build needed more than its $graceMs ms; stopping it")
                    build.cancel()
                }
            }
        }
    }
}
