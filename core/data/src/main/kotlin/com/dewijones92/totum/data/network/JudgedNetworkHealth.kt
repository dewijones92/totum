package com.dewijones92.totum.data.network

import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.common.FirstUses
import com.dewijones92.totum.common.LogOnChange
import com.dewijones92.totum.common.Vitals
import com.dewijones92.totum.data.download.Connectivity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.buffer
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.flow.onCompletion
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.onSubscription
import kotlinx.coroutines.flow.retryWhen
import kotlinx.coroutines.flow.shareIn

public class JudgedNetworkHealth(
    connectivity: Connectivity,
    private val look: () -> LinkObservation,
    scope: CoroutineScope,
    private val clockMs: () -> Long = System::currentTimeMillis,
    private val judge: LinkJudge = LinkJudge(),
    private val recheckMs: Long = RECHECK_MS,
    private val serverBlamed: () -> Boolean = { false },
) : NetworkHealth {

    private val nudges = MutableSharedFlow<Unit>(
        extraBufferCapacity = NUDGE_BUFFER,
        onBufferOverflow = BufferOverflow.DROP_OLDEST,
    )

    private val changes = LogOnChange("network")

    private val shared: SharedFlow<LinkHealth> = merge(connectivity.changes().map { }, nudges, rechecks())
        .map { now() }
        .retryWhen { failure, _ ->
            Diag.warn("network", "dewidebug the shared look at the connection failed; it starts again", failure)
            delay(recheckMs)
            true
        }
        .onStart { Diag.log("network", "dewidebug the shared look at the connection began: every ${recheckMs}ms") }
        .onCompletion { Diag.log("network", "dewidebug the shared look at the connection stopped: nobody listens") }
        .buffer(SHARED_BUFFER, BufferOverflow.DROP_OLDEST)
        .shareIn(scope, SharingStarted.WhileSubscribed())

    override fun now(): LinkHealth {
        val seen = look().let { if (it.online) it else it.copy(downstreamKbps = null) }
        val verdict = judge.judge(seen, clockMs())
        logChange(verdict)
        return LinkHealth(verdict.quality, seen.metered)
    }

    override fun changes(): Flow<LinkHealth> = shared
        .onSubscription { emit(now()) }
        .distinctUntilChanged()

    override fun noteTrouble(trouble: LinkTrouble) {
        if (trouble == LinkTrouble.PLAYBACK_STALL && stallIsTheServers()) return
        judge.noteTrouble(trouble, clockMs())
        Diag.log("network", "dewidebug network trouble noted: $trouble")
        nudges.tryEmit(Unit)
    }

    private fun stallIsTheServers(): Boolean {
        val kbps = look().downstreamKbps
        val blamed = serverBlamed()
        Diag.log(
            "network",
            "dewidebug network trouble PLAYBACK_STALL ${if (blamed && LinkJudge.linkIsFast(kbps)) "NOT " else ""}" +
                "counted against the link [serverBlamed=$blamed linkKbps=${kbps ?: "unknown"} " +
                "fastFrom=${LinkJudge.GOOD_ABOVE_KBPS}]",
        )
        if (!blamed || !LinkJudge.linkIsFast(kbps)) return false
        Vitals.add("network.stallsBlamedOnTheServer")
        FirstUses.note(
            FirstUses.Feature.STALL_BLAMED_ON_THE_SERVER,
            "serverBlamed=$blamed linkKbps=${kbps ?: "unknown"} fastFrom=${LinkJudge.GOOD_ABOVE_KBPS}",
            "the playback stall was not counted against the link",
        )
        return true
    }

    private fun rechecks(): Flow<Unit> = flow {
        while (true) {
            delay(recheckMs)
            emit(Unit)
        }
    }

    private fun logChange(verdict: LinkJudge.Verdict) {
        val before = changes.lastSignature(HEALTH_KEY)
        changes.log(
            HEALTH_KEY,
            verdict.quality.name,
            "dewidebug network health ${before ?: "unknown"} -> ${verdict.quality}: ${verdict.why}",
        )
    }

    public companion object {
        public const val RECHECK_MS: Long = 15_000L
        private const val NUDGE_BUFFER = 8
        private const val SHARED_BUFFER = 8
        private const val HEALTH_KEY = "health"
    }
}
