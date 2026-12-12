package com.dewijones92.totum.data.network

import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.common.FirstUses
import com.dewijones92.totum.common.LogOnChange
import com.dewijones92.totum.common.Vitals
import com.dewijones92.totum.data.download.Connectivity
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.flow.onStart

public class JudgedNetworkHealth(
    private val connectivity: Connectivity,
    private val downstreamKbps: () -> Int?,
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

    override fun now(): LinkHealth {
        val signal = connectivity.now()
        val kbps = if (signal.online) downstreamKbps() else null
        val verdict = judge.judge(LinkObservation(signal.online, signal.metered, kbps), clockMs())
        logChange(verdict)
        return LinkHealth(verdict.quality, signal.metered)
    }

    override fun changes(): Flow<LinkHealth> = merge(connectivity.changes().map { }, nudges, rechecks())
        .map { now() }
        .onStart { emit(now()) }
        .distinctUntilChanged()

    override fun noteTrouble(trouble: LinkTrouble) {
        if (trouble == LinkTrouble.PLAYBACK_STALL && stallIsTheServers()) return
        judge.noteTrouble(trouble, clockMs())
        Diag.log("network", "dewidebug network trouble noted: $trouble")
        nudges.tryEmit(Unit)
    }

    private fun stallIsTheServers(): Boolean {
        val kbps = downstreamKbps()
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
        private const val HEALTH_KEY = "health"
    }
}
