package com.dewijones92.totum.cast

import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.operations.Operations
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull

suspend fun settleCastHandOver(operations: Operations, before: String) {
    delay(MOVE_STARTS_MS)
    val settled = withTimeoutOrNull(MOVE_WAIT_MS) {
        operations.running.first { running -> running.none { it.key == CAST_MOVE_KEY } }
    }
    Diag.log(
        "cast",
        "dewidebug waited for the cast hand-over before starting $before: settled=${settled != null} " +
            "(${MOVE_STARTS_MS}ms head start, up to ${MOVE_WAIT_MS}ms)",
    )
}

internal const val CAST_MOVE_KEY = "cast-move"
private const val MOVE_STARTS_MS = 1_500L
private const val MOVE_WAIT_MS = 20_000L
