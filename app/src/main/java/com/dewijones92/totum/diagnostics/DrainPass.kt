package com.dewijones92.totum.diagnostics

import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.diagnostics.DiagnosticsUploader.Companion.MS_PER_SECOND
import kotlinx.coroutines.CancellationException
import java.io.File

internal class DrainPass(val trigger: DrainTrigger, val startedMs: Long, val answersForAll: Boolean) {
    val handled = mutableSetOf<String>()
    var announced = 0
    var moved = false
    val progressed: Boolean get() = moved || delivered > 0 || settled > 0
    var why: WaitReason? = null
    var detailsWhy: WaitReason? = null
    var settled = 0
    var delivered = 0
    var attempted = 0
    var answered = 0
    var refused = 0
}

internal class DrainLimits(
    private val pending: () -> List<File>,
    private val passBudgetMs: Long,
    val now: () -> Long,
    val hasNetwork: () -> Boolean,
    private val partMoved: () -> Unit,
) {
    fun leftMs(startedMs: Long): Long = passBudgetMs - (now() - startedMs)

    fun trip(pass: DrainPass, betweenParts: suspend () -> Unit = {}) = Trip(
        leftMs = { leftMs(pass.startedMs) },
        online = hasNetwork,
        betweenParts = betweenParts,
        moved = {
            pass.moved = true
            partMoved()
        },
    )

    fun outOfTime(pass: DrainPass, handled: Set<String>): Boolean {
        if (leftMs(pass.startedMs) >= 0) return false
        val left = pending().count { it.name !in handled }
        Diag.log(
            "diagnostics",
            "${pass.trigger.label}: this pass used up its time budget of ${passBudgetMs / MS_PER_SECOND} s; " +
                "$left item(s) left for the next pass",
        )
        return true
    }

    fun waitReasonFor(reply: SinkReply): WaitReason = when {
        !hasNetwork() -> WaitReason.NO_NETWORK
        reply.moved -> WaitReason.PART_SENT
        reply.code == null -> WaitReason.PI_NO_REPLY
        else -> WaitReason.PI_ERROR
    }
}

internal inline fun replyOr(failure: String, post: () -> SinkReply): SinkReply = runCatching { post() }
    .getOrElse { error ->
        if (error is CancellationException) throw error
        Diag.warn("diagnostics", failure, error)
        SinkReply.NOT_POSTED
    }

internal fun reportKind(file: File): String = runCatching {
    file.reader().use { reader ->
        val head = CharArray(KIND_SEARCH_CHARS)
        val read = reader.read(head).coerceAtLeast(0)
        KIND.find(String(head, 0, read))?.groupValues?.get(1)
    }
}.getOrNull() ?: "unknown"

private const val KIND_SEARCH_CHARS = 512
private val KIND = Regex("\"kind\"\\s*:\\s*\"([a-z-]+)\"")
