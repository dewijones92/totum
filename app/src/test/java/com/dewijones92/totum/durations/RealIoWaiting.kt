package com.dewijones92.totum.durations

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.withContext

private const val STEP_MS = 500L
private const val PAUSE_MS = 10L
private const val QUIET_ROUNDS = 20
private const val LIMIT_MS = 5_000L

@OptIn(ExperimentalCoroutinesApi::class)
internal suspend fun TestScope.eventually(what: String, condition: () -> Boolean) {
    val deadline = System.nanoTime() + LIMIT_MS * NANOS_PER_MS
    while (!condition()) {
        if (System.nanoTime() > deadline) throw AssertionError("gave up waiting for $what")
        advanceTimeBy(STEP_MS)
        runCurrent()
        withContext(Dispatchers.Default) { delay(PAUSE_MS) }
    }
}

@OptIn(ExperimentalCoroutinesApi::class)
internal suspend fun TestScope.quiet(signature: () -> Any?) {
    var last: Any? = null
    var steady = 0
    while (steady < QUIET_ROUNDS) {
        advanceTimeBy(STEP_MS)
        runCurrent()
        withContext(Dispatchers.Default) { delay(PAUSE_MS) }
        val now = signature()
        if (now == last) {
            steady++
        } else {
            steady = 0
            last = now
        }
    }
}

private const val NANOS_PER_MS = 1_000_000L
