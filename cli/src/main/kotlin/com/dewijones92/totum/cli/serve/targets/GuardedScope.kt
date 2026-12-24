package com.dewijones92.totum.cli.serve.targets

import com.dewijones92.totum.common.Diag
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.coroutineScope

internal fun CoroutineScope.guarded(tag: String, what: String): CoroutineScope {
    val handler = CoroutineExceptionHandler { _, error ->
        Diag.warn(tag, "dewidebug $what threw and was caught, so the server carries on", error)
    }
    return CoroutineScope(coroutineContext + SupervisorJob(coroutineContext[Job]) + handler)
}

internal suspend fun <T> withGuardedWork(tag: String, block: suspend CoroutineScope.() -> T): T = coroutineScope {
    val work = guarded(tag, "a background job")
    try {
        work.block()
    } finally {
        work.cancel()
    }
}
